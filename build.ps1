# Compiles the git core without Rider's jars, tests it in throwaway repositories and builds build/distributions/MergeWithoutCheckout-<version>.zip against the locally installed Rider.
# Then a Rider of its own, with separate settings, has to load the plugin; with -Probe it also merges there in Rider's real windows, in repositories made for that. Windows may flash up.
# With -RepositoryUrl it also writes updatePlugins.xml for a custom plugin repository hosted at that URL.
# Usage: ./build.ps1 [-RiderHome <path>] [-Probe] [-Jdeps <path to jdeps.exe>] [-RepositoryUrl https://host/path]
param(
    [string]$RiderHome = "$env:LOCALAPPDATA\Programs\Rider",
    [switch]$Probe,
    [string]$Jdeps,
    [string]$RepositoryUrl
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$javac = Join-Path $RiderHome 'jbr\bin\javac.exe'
$java = Join-Path $RiderHome 'jbr\bin\java.exe'
if (-not (Test-Path $javac)) { throw "javac not found at $javac; pass -RiderHome" }
$ide = (@("$RiderHome\lib") + ('platform-vcs-plugin', 'vcs-git', 'vcs-github' | ForEach-Object { "$RiderHome\plugins\$_\lib" }) | ForEach-Object { "$_\*;$_\modules\*" }) -join ';'

$build = Join-Path $root 'build'
if (Test-Path $build) { Remove-Item $build -Recurse -Force }
$classes, $tests, $plugin, $github = 'classes', 'test-classes', 'plugin', 'github' | ForEach-Object { (New-Item -ItemType Directory -Force (Join-Path $build $_)).FullName }
function Invoke-Javac([string]$Sources, [string]$Out, [string]$Classpath, [string[]]$Options) {
    $files = @(Get-ChildItem (Join-Path $root $Sources) -Recurse -Filter *.java | ForEach-Object { $_.FullName })
    $cp = if ($Classpath) { @('-cp', $Classpath) } else { @() }
    & $javac --release 21 -encoding UTF-8 @Options @cp -d $Out @files
    if ($LASTEXITCODE) { throw "javac failed for $Sources" }
}
Invoke-Javac 'src\main\java' $classes '' @('-Xlint:all')
Invoke-Javac 'src\test\java' $tests $classes @('-Xlint:all')
Invoke-Javac 'src\plugin\java' $plugin "$classes;$ide" @('-nowarn', '-proc:none')
Invoke-Javac 'src\github\java' $github "$classes;$plugin;$ide" @('-nowarn', '-proc:none')
& $java '-Dstdout.encoding=UTF-8' -cp "$classes;$tests" com.byteplugins.nocheckout.core.CoreTest
if ($LASTEXITCODE) { throw 'core tests failed' }
Copy-Item (Join-Path $root 'src\plugin\resources\*') $plugin -Recurse
Copy-Item (Join-Path $root 'src\github\resources\*') $github -Recurse
[xml]$descriptor = Get-Content (Join-Path $plugin 'META-INF\plugin.xml') -Encoding UTF8
$info = $descriptor.'idea-plugin'
$version = $info.version

# javac sees every jar of Rider, the installed plugin only the modules it declares; a missing one would be a NoClassDefFoundError there.
if (-not $Jdeps) { $Jdeps = Get-ChildItem "$env:ProgramFiles\Java\*\bin\jdeps.exe" -ErrorAction Ignore | Select-Object -First 1 -ExpandProperty FullName }
if ($Jdeps) {
    # Part of the platform's own class loader and closed to plugins: declaring it keeps the plugin from loading.
    $embedded = @('core', 'core.impl', 'core.ui', 'editor.ui', 'diff', 'ide', 'ide.core', 'ide.impl', 'util', 'util.ui', 'analysis' | ForEach-Object { "intellij.platform.$_" })
    # These come with the plugin they belong to.
    $owners = @{ 'intellij.vcs.github' = 'org.jetbrains.plugins.github' }
    foreach ($part in @($plugin, $info), @($github, ([xml](Get-Content (Join-Path $github 'com.byte.nocheckout.github.xml') -Encoding UTF8)).'idea-plugin')) {
        $used = & $Jdeps --multi-release 21 --ignore-missing-deps -verbose:package -cp "$classes;$plugin;$RiderHome\lib\*;$RiderHome\plugins\platform-vcs-plugin\lib\modules\*;$RiderHome\plugins\vcs-git\lib\*;$RiderHome\plugins\vcs-git\lib\modules\*;$RiderHome\plugins\vcs-github\lib\*" $part[0] | Select-String '->\s+(?:com\.intellij|git4idea|org\.jetbrains\.plugins|kotlinx)\S*\s+(\S+\.jar)\s*$' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Sort-Object -Unique
        if (-not $used) { throw 'jdeps found no use of Rider at all' }
        $declared = @($part[1].dependencies.module.name) + @($part[1].dependencies.plugin.id)
        $missing = @($used | Where-Object { $_ -like 'intellij.*' } | ForEach-Object { $_ -replace '\.jar$' } | Where-Object { $_ -notin $declared -and $_ -notin $embedded -and $owners[$_] -notin $declared })
        if ($missing) { throw "$(Split-Path $part[0] -Leaf) does not declare: $($missing -join ', ')" }
        Write-Host "Rider jars used by $(Split-Path $part[0] -Leaf): $($used -join ', ')"
    }
} else { Write-Warning 'jdeps not found: the module dependencies in plugin.xml were not checked' }

Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
function New-Jar([string]$Path, [string[]]$Folders) {
    $z = [IO.Compression.ZipFile]::Open($Path, 'Create')
    try {
        foreach ($dir in $Folders) {
            foreach ($f in Get-ChildItem $dir -Recurse -File) {
                [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, $f.FullName, $f.FullName.Substring($dir.Length).TrimStart('\').Replace('\', '/')) | Out-Null
            }
        }
    } finally { $z.Dispose() }
}
$jar = Join-Path $build 'mergewithoutcheckout.jar'
New-Jar $jar $classes, $plugin
# A part of its own, which Rider leaves out where its GitHub plugin is disabled.
$githubJar = Join-Path $build 'com.byte.nocheckout.github.jar'
New-Jar $githubJar $github
$dist = (New-Item -ItemType Directory -Force (Join-Path $build 'distributions')).FullName
$zipPath = Join-Path $dist "MergeWithoutCheckout-$version.zip"
$z = [IO.Compression.ZipFile]::Open($zipPath, 'Create')
try {
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, $jar, 'MergeWithoutCheckout/lib/mergewithoutcheckout.jar') | Out-Null
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, $githubJar, 'MergeWithoutCheckout/lib/modules/com.byte.nocheckout.github.jar') | Out-Null
} finally { $z.Dispose() }

# A Rider of its own, with separate settings and no window, has to accept the plugin; it logs the reason when it does not.
$iso = (New-Item -ItemType Directory -Force (Join-Path $build 'rider')).FullName
Expand-Archive $zipPath (Join-Path $iso 'plugins')
$properties = Join-Path $iso 'idea.properties'
$base = $iso.Replace('\', '/')
# Its problems are ours: without the last line it would send them to JetBrains by itself.
[IO.File]::WriteAllLines($properties, [string[]](@('config', 'system', 'log', 'plugins' | ForEach-Object { "idea.$_.path=$base/$_" }) + 'ea.auto.report.allowed=false' + 'idea.trust.all.projects=true'))
function Start-Rider([string[]]$Arguments, [int]$Seconds) {
    $env:RIDER_PROPERTIES = $properties
    try { $p = Start-Process (Join-Path $RiderHome 'bin\rider.exe') -ArgumentList $Arguments -PassThru } finally { $env:RIDER_PROPERTIES = $null }
    if (-not $p.WaitForExit($Seconds * 1000)) { $p.Kill($true); Write-Warning "Rider was stopped after $Seconds seconds" }
    # Its browser helpers can outlive it and keep files here open. Only this Rider's have this folder on their command line.
    Get-CimInstance Win32_Process -Filter "Name='cef_server.exe'" | Where-Object { $_.CommandLine -and $_.CommandLine.Contains($iso) } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction Ignore }
}
function Assert-Loads([string]$Where) {
    Start-Rider @('listBundledPlugins', "`"$iso\bundled.txt`"") 60
    $log = Get-Content (Join-Path $iso 'log\idea.log') -Encoding UTF8
    $log | Select-String 'com\.byte(plugins)?\.nocheckout.*(isn.t loaded|not visible|depends on)' | Select-Object -First 3 | ForEach-Object { Write-Warning $_.Line }
    if (-not ($log | Select-String 'Loaded custom plugins:.*Merge Without Checkout \(')) { throw "Rider $Where did not load the plugin" }
    Write-Host "Rider $Where loads the plugin"
}
$disabled = Join-Path (New-Item -ItemType Directory -Force (Join-Path $iso 'config')).FullName 'disabled_plugins.txt'
[IO.File]::WriteAllText($disabled, "org.jetbrains.plugins.github`n")
Assert-Loads 'without its GitHub plugin'
Remove-Item $disabled, (Join-Path $iso 'log\idea.log')
Assert-Loads 'with everything'

if ($Probe) {
    $probeClasses = (New-Item -ItemType Directory -Force (Join-Path $build 'probe-classes')).FullName
    Invoke-Javac 'src\probe\java' $probeClasses "$classes;$plugin;$github;$ide" @('-nowarn', '-proc:none')
    Copy-Item (Join-Path $root 'src\probe\resources\*') $probeClasses -Recurse
    # Only now: the very first start of a new Rider would stop at its welcome wizard.
    $lib = (New-Item -ItemType Directory -Force (Join-Path $iso 'plugins\MergeWithoutCheckoutProbe\lib')).FullName
    [IO.Compression.ZipFile]::CreateFromDirectory($probeClasses, (Join-Path $lib 'probe.jar'))
    $repositories = (New-Item -ItemType Directory -Force (Join-Path $build 'repositories')).FullName
    & (Join-Path (git --exec-path) '..\..\..\bin\bash.exe') (Join-Path $root 'src\probe\repository.sh').Replace('\', '/') $repositories.Replace('\', '/')
    if ($LASTEXITCODE) { throw 'the repositories for the probe could not be made' }
    $report = Join-Path $iso 'probe.txt'
    Start-Rider @('nocheckoutProbe', "`"$report`"", "`"$repositories`"") 300
    if (Test-Path $report) { Get-Content $report -Encoding UTF8 }
    if (-not (Test-Path $report) -or (Get-Content $report -Tail 1) -ne 'OK') { throw 'the plugin found problems inside Rider' }
}
Write-Host "Built $zipPath"
Write-Host ('SHA-256 ' + (Get-FileHash $zipPath -Algorithm SHA256).Hash)

if ($RepositoryUrl) {
    $zipName = Split-Path $zipPath -Leaf
    $base = $RepositoryUrl.TrimEnd('/')
    $esc = { param($s) [Security.SecurityElement]::Escape($s) }
    $repo = @"
<?xml version="1.0" encoding="UTF-8"?>
<plugins>
  <plugin id="$(& $esc $info.id)" url="$(& $esc "$base/$zipName")" version="$(& $esc $version)">
    <idea-version since-build="$(& $esc $info.'idea-version'.'since-build')"/>
    <name>$(& $esc $info.name)</name>
    <vendor>$(& $esc $info.vendor)</vendor>
    <description><![CDATA[$($info.description.'#cdata-section')]]></description>
    <change-notes><![CDATA[$($info.'change-notes'.'#cdata-section')]]></change-notes>
  </plugin>
</plugins>
"@
    [IO.File]::WriteAllText((Join-Path $dist 'updatePlugins.xml'), $repo, (New-Object Text.UTF8Encoding $false))
}
