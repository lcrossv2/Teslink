param([switch]$Offline, [switch]$Headless)

$ErrorActionPreference = 'Stop'
$taskWorkspace = Split-Path -Parent $PSScriptRoot
$taskSource = Join-Path $taskWorkspace '.tooling\receiver-source'
$taskRevision = '4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa'
$taskPatch = Join-Path $taskWorkspace 'third_party\open-headunit\receiver.patch'

function Invoke-SourceGit([string[]]$taskArguments) {
    & git -C $taskSource -c "safe.directory=$taskSource" @taskArguments
    if ($LASTEXITCODE -ne 0) { throw "Source Git command failed: $taskArguments" }
}
if (-not (Test-Path -LiteralPath $taskSource)) {
    if ($Offline) { throw 'The pinned receiver source must be downloaded once before an offline build' }
    [void](New-Item -ItemType Directory -Force -Path (Split-Path -Parent $taskSource))
    & git clone --no-checkout --filter=blob:none https://github.com/andreknieriem/open-headunit.git $taskSource
    if ($LASTEXITCODE -ne 0) { throw 'Receiver source download failed' }
    Invoke-SourceGit @('fetch', '--depth', '1', 'origin', $taskRevision)
    Invoke-SourceGit @('checkout', '--detach', $taskRevision)
}
$taskHead = & git -C $taskSource -c "safe.directory=$taskSource" rev-parse HEAD
if ($LASTEXITCODE -ne 0 -or $taskHead -ne $taskRevision) { throw 'Pinned source revision mismatch; existing work was preserved' }
& git -C $taskSource -c "safe.directory=$taskSource" apply --reverse --check $taskPatch 2>$null
if ($LASTEXITCODE -ne 0) {
    Invoke-SourceGit @('apply', '--check', $taskPatch)
    Invoke-SourceGit @('apply', $taskPatch)
}
if (-not $env:JAVA_HOME) {
    $taskLocalJdk = Join-Path $taskWorkspace '.tooling\jdk\jdk-17.0.20.1+1'
    if (Test-Path -LiteralPath $taskLocalJdk) { $env:JAVA_HOME = $taskLocalJdk }
}
if (-not $env:ANDROID_SDK_ROOT) {
    if ($env:ANDROID_HOME) { $env:ANDROID_SDK_ROOT = $env:ANDROID_HOME }
    else {
        $taskLocalSdk = Join-Path $taskWorkspace '.tooling\android-sdk'
        if (Test-Path -LiteralPath $taskLocalSdk) { $env:ANDROID_SDK_ROOT = $taskLocalSdk }
    }
}
if (-not $env:GRADLE_USER_HOME) {
    $taskLocalGradle = Join-Path $taskWorkspace '.tooling\gradle-home'
    if (Test-Path -LiteralPath $taskLocalGradle) { $env:GRADLE_USER_HOME = $taskLocalGradle }
}
if (-not $env:ANDROID_SDK_ROOT) { throw 'Set ANDROID_SDK_ROOT or ANDROID_HOME to your installed Android SDK' }
$taskArguments = @('-p', $taskSource, ':app:assembleGithubDebug', '-Pandroid.injected.build.abi=arm64-v8a', '-Pkotlin.incremental=false', "-PteslaHubControllerRoot=$taskWorkspace", '--no-daemon')
if ($Offline) { $taskArguments += '--offline' }
if ($Headless) { $taskArguments += '-PteslinkHeadless=true' }
& (Join-Path $taskSource 'gradlew.bat') @taskArguments
if ($LASTEXITCODE -ne 0) { throw 'Teslink APK build failed' }
$taskBuildOutput = if ($Headless) { 'build/teslink-receiver' } else { 'app/build' }
$taskApplicationId = if ($Headless) { 'com.teslahub.receiver' } else { 'com.teslahub.app' }
$taskVersion = '1.4.2'
$taskArtifactPrefix = if ($Headless) { 'Teslink-Receiver' } else { 'Teslink' }
# Keep the signed package version unchanged; suffix only the exported artifact.
$taskArtifactVersion = (Get-Content -LiteralPath (Join-Path $PSScriptRoot 'ArtifactVersion.txt') -Raw).Trim()
if ($taskArtifactVersion -notmatch ('^' + [regex]::Escape($taskVersion) + '\.[0-9]+$')) {
    throw 'ArtifactVersion.txt must contain the upstream version followed by a numeric personal revision'
}
$taskArtifactName = "$taskArtifactPrefix-$taskArtifactVersion-debug.apk"
$taskApks = @(Get-ChildItem -LiteralPath (Join-Path $taskSource $taskBuildOutput) -Recurse -Filter "${taskApplicationId}_${taskVersion}_debug.apk")
if ($taskApks.Count -ne 1) { throw 'Expected exactly one APK for the requested Teslink package' }
$taskArtifact = Join-Path $taskWorkspace ".tooling/$taskArtifactName"
Copy-Item -LiteralPath $taskApks[0].FullName -Destination $taskArtifact
Get-Item -LiteralPath $taskArtifact | Select-Object FullName,Length,LastWriteTime
