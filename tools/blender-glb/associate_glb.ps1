<#
.SYNOPSIS
    把 .glb 的默认打开方式指到 BlenderGLB.exe（双击 = 开 Blender 并导入该模型）。

.DESCRIPTION
    注册三处，缺一不可：

    1) ProgID：HKCU\Software\Classes\SpaceTraveler.GLBBlender
       shell\open\command = "…\BlenderGLB.exe" "%1"
       —— 这是「真正被调用」的那一条。

    2) Applications 注册：HKCU\Software\Classes\Applications\BlenderGLB.exe
       带 SupportedTypes\.glb，让它在「设置 > 默认应用」与「打开方式」里**有名字**，
       而不是一个看不见路径的未知程序。

    3) .glb 的 OpenWithProgids / OpenWithList
       —— 让它出现在右键「打开方式」列表里，用户一次点击就能选。

    第 4 步（清 UserChoice）大概率失败：Windows 10/11 给
    `FileExts\.glb\UserChoice` 加了 Hash 校验与 ACL 保护，脚本改不动。
    这是设计如此。脚本会退回到「打开一次系统的打开方式对话框」，用户勾一次
    「始终使用此应用」即可，之后双击就归本程序。

.PARAMETER Exe
    BlenderGLB.exe 的路径。默认找 exe 同级、Blender 根目录、或 out\BlenderGLB.exe。

.PARAMETER Undo
    撤销：还原备份，删除本脚本创建的 ProgID 与 Applications 项。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1 -Undo
#>
param(
    [string]$Exe = "",
    [switch]$Undo
)

$ErrorActionPreference = 'Stop'

$ProgId = 'SpaceTraveler.GLBBlender'
$ProgIdLabel = 'GLB 模型（Blender 编辑）'
$BackupDir = Join-Path $PSScriptRoot 'out\assoc-backup'

$ClassesKey = 'HKCU\Software\Classes\.glb'
$FileExtsKey = 'HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\.glb'
$ProgIdKey = "HKCU:\Software\Classes\$ProgId"


function Find-Exe {
    <# 按优先级找 BlenderGLB.exe。

       为什么优先用「Blender 目录里的那一份」而不是 out\ 里的构建产物：
       关联注册的是绝对路径，而 out\ 是打包输出目录（gitignore、随时可删）。
       用户手动删掉 out\ 之后，双击 .glb 就会指向一个不存在的文件。
       Blender 目录那份是「部署」后的稳定位置 —— 而它在哪里，工具自己的配置文件
       （%APPDATA%\SpaceTraveler\blender-glb-tool.json 的 blender_exe）已经记着。 #>
    if ($Exe) { return (Resolve-Path $Exe).Path }

    $candidates = New-Object System.Collections.Generic.List[string]

    $configPath = Join-Path $env:APPDATA 'SpaceTraveler\blender-glb-tool.json'
    if (Test-Path $configPath) {
        try {
            $blender = (Get-Content $configPath -Raw -Encoding utf8 | ConvertFrom-Json).blender_exe
            if ($blender) {
                $candidates.Add((Join-Path (Split-Path -Parent $blender) 'BlenderGLB.exe'))
            }
        } catch {
            Write-Host "  [提示] 配置文件读不出来，跳过（$configPath）"
        }
    }

    $candidates.Add((Join-Path $PSScriptRoot 'BlenderGLB.exe'))
    $candidates.Add((Join-Path $PSScriptRoot 'out\BlenderGLB.exe'))
    $candidates.Add('E:\blender-5.4.0-release\BlenderGLB.exe')

    foreach ($candidate in $candidates) {
        if (Test-Path $candidate) { return (Resolve-Path $candidate).Path }
    }
    throw "找不到 BlenderGLB.exe。先打包并部署（pack.ps1 -InstallTo <Blender 目录>），或用 -Exe 指定路径。"
}


function Export-RegKey {
    <# 备份注册表键到 .reg；键不存在返回 $null（表示撤销时应删除而不是导入）。

       已有备份不覆盖：第二次运行时若覆盖，备份存的就成了「已改过的状态」，
       撤销时还原不回最原始那份。 #>
    param([string]$Path, [string]$Name)
    $target = Join-Path $BackupDir "$Name.reg"
    if (Test-Path $target) {
        Write-Host "  [备份] 已存在，保留原始备份：$target"
        return $target
    }
    & reg.exe query $Path 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "  [备份] $Path 原本不存在（撤销时将删除而非还原）"
        return $null
    }
    & reg.exe export $Path $target /y | Out-Null
    Write-Host "  [备份] $Path -> $target"
    return $target
}


function Set-RegDefault {
    <# 写默认值。用 .NET API 而不是 reg.exe，避免中文与引号转义踩坑。 #>
    param([string]$Path, [string]$Value)
    if (-not (Test-Path $Path)) { New-Item -Path $Path -Force | Out-Null }
    Set-Item -Path $Path -Value $Value -Force
}


function Set-RegString {
    <# 写一个具名字符串值（REG_SZ）。 #>
    param([string]$Path, [string]$Name, [string]$Value)
    if (-not (Test-Path $Path)) { New-Item -Path $Path -Force | Out-Null }
    New-ItemProperty -Path $Path -Name $Name -Value $Value -PropertyType String -Force | Out-Null
}


if ($Undo) {
    Write-Host '== 撤销 .glb 关联 =='
    if (-not (Test-Path $BackupDir)) {
        throw "没有备份目录：$BackupDir；无法确认原始状态，请到「设置 > 默认应用」手动改回。"
    }
    foreach ($name in 'classes', 'fileexts') {
        $file = Join-Path $BackupDir "$name.reg"
        if (Test-Path $file) {
            & reg.exe import $file | Out-Null
            Write-Host "  [还原] $file"
        } else {
            $key = if ($name -eq 'classes') { $ClassesKey } else { $FileExtsKey }
            & reg.exe delete $key /f 2>$null | Out-Null
            Write-Host "  [删除] $key（备份显示原本没有）"
        }
    }
    foreach ($key in $ProgIdKey, 'HKCU:\Software\Classes\Applications\BlenderGLB.exe') {
        if (Test-Path $key) {
            Remove-Item $key -Recurse -Force
            Write-Host "  [删除] $key"
        }
    }
    Write-Host '完成。可能要重启资源管理器才生效。'
    exit 0
}


Write-Host '== 关联 .glb -> BlenderGLB.exe =='
$exePath = Find-Exe
Write-Host "  目标程序：$exePath"
New-Item -ItemType Directory -Force -Path $BackupDir | Out-Null

Write-Host '-- 1/5 备份现有注册项'
Export-RegKey -Path $ClassesKey -Name 'classes' | Out-Null
Export-RegKey -Path $FileExtsKey -Name 'fileexts' | Out-Null

Write-Host '-- 2/5 注册 ProgID'
Set-RegDefault -Path $ProgIdKey -Value $ProgIdLabel
Set-RegDefault -Path "$ProgIdKey\DefaultIcon" -Value ('"{0}",0' -f $exePath)
Set-RegDefault -Path "$ProgIdKey\shell\open\command" -Value ('"{0}" "%1"' -f $exePath)
Set-RegString -Path $ProgIdKey -Name 'FriendlyTypeName' -Value 'GLB 3D 模型'

Write-Host '-- 3/5 注册到 Applications（让它在「打开方式」里有名字）'
$appKey = 'HKCU:\Software\Classes\Applications\BlenderGLB.exe'
Set-RegDefault -Path $appKey -Value $ProgIdLabel
Set-RegString -Path $appKey -Name 'FriendlyAppName' -Value 'BlenderGLB（Blender 导入器）'
Set-RegDefault -Path "$appKey\DefaultIcon" -Value ('"{0}",0' -f $exePath)
Set-RegDefault -Path "$appKey\shell\open\command" -Value ('"{0}" "%1"' -f $exePath)
# 值内容留空是规范写法：Applications\<exe>\SupportedTypes\<ext> 只要键存在即可
Set-RegDefault -Path "$appKey\SupportedTypes\.glb" -Value ''

Write-Host '-- 4/5 指向 .glb'
Set-RegDefault -Path "HKCU:\Software\Classes\.glb" -Value $ProgId
$openWith = 'HKCU:\Software\Classes\.glb\OpenWithProgids'
if (-not (Test-Path $openWith)) { New-Item -Path $openWith -Force | Out-Null }
if ($null -eq (Get-Item $openWith).GetValue($ProgId)) {
    New-ItemProperty -Path $openWith -Name $ProgId -Value ([byte[]]@()) -PropertyType Binary -Force | Out-Null
}
$openWithList = 'HKCU:\Software\Classes\.glb\OpenWithList'
if (-not (Test-Path $openWithList)) { New-Item -Path $openWithList -Force | Out-Null }
if ($null -eq (Get-Item $openWithList).GetValue('BlenderGLB.exe')) {
    New-ItemProperty -Path $openWithList -Name 'BlenderGLB.exe' -Value '' -PropertyType String -Force | Out-Null
}

Write-Host '-- 5/5 清除 UserChoice（它带哈希校验，优先级高于 Classes）'
$userChoice = "$FileExtsKey\UserChoice"
$needsManual = $false
if (Test-Path "HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\.glb\UserChoice") {
    $current = (Get-ItemProperty "HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\.glb\UserChoice" -Name ProgId).ProgId
    if ($current -eq $ProgId) {
        Write-Host '    UserChoice 已经指向本程序，无需处理'
    } else {
        try {
            & reg.exe delete $userChoice /f | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'reg delete 返回非零' }
            Write-Host "    已清除（原值 $current 已在 fileexts.reg 里备份）"
        } catch {
            Write-Warning "无法清除 UserChoice（当前指向 $current）：$_"
            $needsManual = $true
        }
    }
} else {
    Write-Host '    原本就没有 UserChoice'
}

Write-Host ''
Write-Host '-- 验证 --'
& reg.exe query 'HKCR\.glb' 2>&1 | Select-Object -First 3
& reg.exe query "HKCR\$ProgId\shell\open\command" 2>&1 | Select-Object -Last 2

if ($needsManual) {
    Write-Host ''
    Write-Host '⚠ 最后一步系统不让脚本改：UserChoice 有 ACL 与哈希双重保护，reg delete 直接 Access denied。'
    Write-Host '  这不是脚本出错 —— Windows 10/11 就是这么设计的（防止程序偷偷抢默认打开方式）。'
    Write-Host '  下面自动打开「设置 > 默认应用」并定位到 .glb，选一次即可：'
    Write-Host '    1) 在弹出的页面里找到 .glb'
    Write-Host '    2) 选「BlenderGLB（Blender 导入器）」'
    Write-Host ''
    Write-Host '  或者：右键任意 .glb → 打开方式 → BlenderGLB（Blender 导入器）→ 勾「始终使用」。'
    Write-Host ''
    # Win11 的深链：直接跳到「按文件类型选择默认应用」并预选 .glb。
    # 实测（Build 26200）能打开「设置」窗口；该页面是 UWP/XAML，
    # 无法用截图取证，所以这里只负责打开，选择交给用户。
    Start-Process 'ms-settings:defaultapps?fileExtension=.glb'
} else {
    Write-Host ''
    Write-Host '✓ 完成。双击 .glb 即会打开 BlenderGLB 并导入该模型。'
}

Write-Host ''
Write-Host "备份目录：$BackupDir"
Write-Host "撤销    ：powershell -ExecutionPolicy Bypass -File tools\blender-glb\associate_glb.ps1 -Undo"
