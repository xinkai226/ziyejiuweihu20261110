# 九尾 Forge 一键出包 + 部署到测试整合包
# 用法：在工程目录执行  .\deploy.ps1      （加 -NoBuild 只部署，不编译）
# 想顺带确认某个类/资源真进了包： -Check 'com/ziyete/jiuwei/compat/GodKarma.class','assets/jiuwei/...'
param([switch]$NoBuild, [string[]]$Check = @())

$ErrorActionPreference = 'Stop'
$sw = [System.Diagnostics.Stopwatch]::StartNew()
$proj = 'E:\Cwenjian\文档\开发\ziyetezhibb\jiuwei'
$mods = 'D:\min\hHySElw8_Release 2.8.3\.minecraft\versions\1.20.1-Forge_47.4.16\mods'
$env:JAVA_HOME = 'C:\Users\Administrator\.jdks\jdk-17.0.21.1+2'

$ver = (Select-String -LiteralPath "$proj\gradle.properties" -Pattern '^mod_version=').Line -replace '^mod_version=',''
$ver = $ver.Trim()
Write-Host "目标版本：$ver" -ForegroundColor Cyan

if (-not $NoBuild) {
    Write-Host "编译打包中..." -ForegroundColor Yellow
    $log = "$proj\build\deploy_build.log"
    # 只跑 jar + renameJar（跳过 build 里的 check/报告），产出就是 build/libs/jiuwei-<ver>.jar
    # 注意：不要加 --offline，ForgeGradle 的 mavenizer 在源码改动后可能要去补映射文件，离线会直接失败
    cmd /c "chcp 65001 >nul & cd /d `"$proj`" & gradlew.bat renameJar --console=plain 2>&1" > $log
    $ok = Select-String -LiteralPath $log -Pattern 'BUILD SUCCESSFUL' -Quiet
    if (-not $ok) {
        Write-Host "编译失败，看 $log" -ForegroundColor Red
        Get-Content -LiteralPath $log -Encoding UTF8 | Select-String -Pattern 'error:|FAILED|BUILD' | Select-Object -Last 25 | ForEach-Object { $_.Line }
        exit 1
    }
    Write-Host ("编译完成 {0:N1}s" -f $sw.Elapsed.TotalSeconds) -ForegroundColor Green
}

$jar = "$proj\build\libs\jiuwei-$ver.jar"
if (-not (Test-Path -LiteralPath $jar)) { Write-Host "没找到产物 $jar" -ForegroundColor Red; exit 1 }

# 备份并移除 mods 里旧的 jiuwei（同名 .bak 先删掉，只保留最新一份备份）
Get-ChildItem -LiteralPath $mods -Filter 'jiuwei-*.jar' | ForEach-Object {
    $bak = $_.FullName + '.bak'
    if (Test-Path -LiteralPath $bak) { Remove-Item -LiteralPath $bak -Force }
    Rename-Item -LiteralPath $_.FullName -NewName ($_.Name + '.bak') -Force
    Write-Host "旧版已改名为 $($_.Name).bak" -ForegroundColor DarkGray
}

Copy-Item -LiteralPath $jar -Destination (Join-Path $mods "jiuwei-$ver.jar") -Force

$size = (Get-Item -LiteralPath (Join-Path $mods "jiuwei-$ver.jar")).Length

# 静态体检（0 成本，不用进游戏）：版本号、条目数、指定的关键类/资源是否真在包里
$z = [System.IO.Compression.ZipFile]::OpenRead((Join-Path $mods "jiuwei-$ver.jar"))
$mt = $z.Entries | Where-Object { $_.FullName -eq 'META-INF/mods.toml' }
$sr = New-Object System.IO.StreamReader($mt.Open()); $toml = $sr.ReadToEnd(); $sr.Close()
$jarVer = [regex]::Match($toml, 'version\s*=\s*"(.*?)"').Groups[1].Value
Write-Host ("体检：mods.toml version={0}，条目 {1}" -f $jarVer, $z.Entries.Count) -ForegroundColor Cyan
if ($jarVer -ne $ver) { Write-Host "警告：jar 内版本与 gradle.properties 不一致" -ForegroundColor Red }
foreach ($c in $Check) {
    if ($z.Entries | Where-Object { $_.FullName -eq $c }) { Write-Host "  ✔ $c" -ForegroundColor Green }
    else { Write-Host "  ✘ 缺少 $c" -ForegroundColor Red }
}
$z.Dispose()

$sw.Stop()
Write-Host ("已部署 jiuwei-{0}.jar → 测试整合包 mods（{1:N0} 字节），总耗时 {2:N0}s" -f $ver, $size, $sw.Elapsed.TotalSeconds) -ForegroundColor Green
Write-Host "重启游戏即可验证。" -ForegroundColor Green
