param([string]$OutputJar = (Join-Path $PSScriptRoot 'build\klepto-dj-preparation.jar'))

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$classes = Join-Path $PSScriptRoot ("build\classes-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$shared = Join-Path $root 'android\app\src\main\java\org\loom\dj'
$sources = @(
    (Join-Path $shared 'BeatGrid.java'),
    (Join-Path $shared 'BeatGridAnalyzer.java'),
    (Join-Path $shared 'BeatGridCodec.java'),
    (Join-Path $shared 'PcmAnalysis.java'),
    (Join-Path $shared 'PreparedBundle.java'),
    (Join-Path $PSScriptRoot 'src\org\loom\dj\DesktopAnalyzer.java'),
    (Join-Path $PSScriptRoot 'src\org\loom\dj\AutoCueAnalyzer.java'),
    (Join-Path $PSScriptRoot 'src\org\loom\dj\AutoCueBundle.java'),
    (Join-Path $PSScriptRoot 'src\org\loom\dj\DesktopSender.java'),
    (Join-Path $PSScriptRoot 'src\org\loom\dj\WindowsApp.java')
)
try {
    & javac -encoding UTF-8 -d $classes $sources
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    Copy-Item -Path (Join-Path $PSScriptRoot 'resources\*') -Destination $classes -Recurse -Force
    & jar --create --file $OutputJar --main-class org.loom.dj.WindowsApp -C $classes .
    if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed.' }
    Write-Host "Built $OutputJar"
} finally {
    Remove-Item -LiteralPath $classes -Recurse -Force
}
