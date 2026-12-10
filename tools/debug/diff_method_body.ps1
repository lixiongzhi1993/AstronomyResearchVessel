# 从两份 `javap -p -c` 输出里抽出**同一个方法**的方法体，逐行对比。
#
# 与 `compare_bytecode.ps1` 配套：那个脚本只报告"哪些方法不同"，这个脚本回答"哪里不同"。
#
# 用法：
#   powershell -File tools/debug/diff_method_body.ps1 -Before <a.txt> -After <b.txt> -Method 'ensureHeadPose'

param(
    [Parameter(Mandatory = $true)][string]$Before,
    [Parameter(Mandatory = $true)][string]$After,
    [Parameter(Mandatory = $true)][string]$Method,
    # 上下文行数（默认两边各 2 行）
    [int]$Context = 2
)

$signaturePattern = '^\s{2}(?:(?:public|private|protected|static|final|abstract|synchronized|native|volatile|transient|synthetic|bridge)\s+)*(?:[\w\.\$]+(?:<[^>]*>)?(?:\[\])?\s+)?[\w\$<>]+\([^\)]*\)'

function Read-MethodBody([string]$path, [string]$methodPattern) {
    $lines = Get-Content $path
    $start = -1
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match $signaturePattern -and $lines[$i] -match $methodPattern) { $start = $i; break }
    }
    if ($start -lt 0) { return $null }
    $body = @()
    for ($i = $start + 1; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match $signaturePattern) { break }
        if ($lines[$i] -match '^\s+\d+:\s') {
            # 指令行：去常量池下标与 lambda 序号，与 compare_bytecode.ps1 同一套归一化
            $body += (($lines[$i] -replace '#\d+', '#' -replace '\$lambda\$\d+', '$lambda$').Trim())
        } elseif ($lines[$i] -match '^\s+(line \d+:|Start|End)\b') {
            # 行号表保留（这里用它定位"改在哪一段源码附近"）
            if ($lines[$i] -match '^\s+line \d+:\s+\d+$') { $body += ('@' + ($lines[$i].Trim() -replace ': .*', '')) }
        }
    }
    return , $body
}

$beforeBody = Read-MethodBody $Before $Method
$afterBody = Read-MethodBody $After $Method

if ($null -eq $beforeBody) { Write-Output "在 Before 里找不到方法：$Method"; exit 2 }
if ($null -eq $afterBody) { Write-Output "在 After 里找不到方法：$Method"; exit 3 }

Write-Output "before 指令数=$($beforeBody.Count)  after 指令数=$($afterBody.Count)"
Write-Output ''

$diff = Compare-Object $beforeBody $afterBody -SyncWindow 40
if (-not $diff) { Write-Output '方法体一致（归一化后）'; exit 0 }

# 只打印有差异的行（带方向标记）
$diff | ForEach-Object {
    $mark = if ($_.SideIndicator -eq '<=') { '  - ' } else { '  + ' }
    Write-Output ($mark + $_.InputObject)
}
