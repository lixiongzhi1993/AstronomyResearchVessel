# 比较两份 `javap -p -c` 输出里**每个方法的方法体**是否一致。
#
# 用途：文件被截断/改写后，验证「恢复后的源码编译出的字节码」与「事故前那份 class」
# 在逐方法层面是否等价。只看方法体指令，不看行号表（行号会因别的区域改动而整体平移）、
# 也不看常量池下标（每次编译都会变）。
#
# 用法：
#   powershell -File tools/debug/compare_bytecode.ps1 -Before <javap输出.txt> -After <javap输出.txt>
#
# 输出：三个清单 —— 只在 Before 有 / 只在 After 有 / 两边都有但方法体不同。

param(
    [Parameter(Mandatory = $true)][string]$Before,
    [Parameter(Mandatory = $true)][string]$After
)

# 方法签名行：两格缩进 + 修饰符 + 名字 + 形参表（javap -p -c 的固定形态）
$signaturePattern = '^\s{2}(?:(?:public|private|protected|static|final|abstract|synchronized|native|volatile|transient|synthetic|bridge)\s+)*(?:[\w\.\$]+(?:<[^>]*>)?(?:\[\])?\s+)?[\w\$<>]+\([^\)]*\)'

function Read-Methods([string]$path) {
    $methods = @{}
    $current = $null
    $body = $null
    foreach ($line in Get-Content $path) {
        if ($line -match $signaturePattern) {
            if ($current) { $methods[$current] = ($body -join "`n") }
            # 用「名字(形参)」当键，前面的修饰符与返回值在重载时不重要，但形参要留
            $name = ($line.Trim() -replace '\s+throws.*$', '')
            $current = $name
            $body = @()
            continue
        }
        if ($null -ne $current) {
            # 行号表与局部变量表不参与比较
            if ($line -match '^\s+line \d+:' -or $line -match '^\s+(Start|End)\s+Length' -or
                $line -match '^\s+Slot|^\s+(LocalVariableTable|LineNumberTable|StackMapTable|MethodParameters)') {
                continue
            }
            if ($line -match '^\s+\d+:\s') {
                # 指令行：去掉常量池下标（#123 → #）与编译器生成的 lambda 序号
                # （`$lambda$490` → `$lambda$`）。lambda 序号是**全局**编号，前面任何一处
                # 增删 lambda 都会让后面全体平移，不归一化会把"没改的方法"误判成"改过"。
                $normalized = $line -replace '#\d+', '#' -replace '\$lambda\$\d+', '$lambda$'
                # javap 会把 `// 注释` 对齐到同一列，前面指令长度不同就会差几个空格 —— 折叠空白
                $normalized = $normalized -replace '\s+', ' '
                $body += $normalized.Trim()
            }
        }
    }
    if ($current) { $methods[$current] = ($body -join "`n") }
    return $methods
}

$beforeMethods = Read-Methods $Before
$afterMethods = Read-Methods $After

Write-Output "方法数：before=$($beforeMethods.Count) after=$($afterMethods.Count)"

$onlyBefore = $beforeMethods.Keys | Where-Object { -not $afterMethods.ContainsKey($_) } | Sort-Object
$onlyAfter = $afterMethods.Keys | Where-Object { -not $beforeMethods.ContainsKey($_) } | Sort-Object

Write-Output ''
Write-Output "=== 只在 before（事故前）有：$($onlyBefore.Count)"
$onlyBefore | ForEach-Object { Write-Output "  - $_" }

Write-Output ''
Write-Output "=== 只在 after（恢复后）有：$($onlyAfter.Count)"
$onlyAfter | ForEach-Object { Write-Output "  + $_" }

$changed = @()
foreach ($name in ($beforeMethods.Keys | Where-Object { $afterMethods.ContainsKey($_) })) {
    if ($beforeMethods[$name] -ne $afterMethods[$name]) { $changed += $name }
}

Write-Output ''
Write-Output "=== 方法体不同：$($changed.Count)"
$changed | Sort-Object | ForEach-Object { Write-Output "  ~ $_" }
