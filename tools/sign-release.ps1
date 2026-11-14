[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$KeyStore,
    [Parameter(Mandatory)][string]$SigningEnv,
    [Parameter(Mandatory)][string]$Output
)

$ErrorActionPreference = 'Stop'
$originalEnvironment = @{}
function Run([string]$Program, [Parameter(ValueFromRemainingArguments)][string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed with exit code $LASTEXITCODE" }
}
function Select-EnvironmentName([string[]]$Names) {
    foreach ($name in $Names) {
        if ([Environment]::GetEnvironmentVariable($name, 'Process')) { return $name }
    }
    throw "Missing signing configuration: $($Names -join ' / ')"
}

$aligned = $null
$signed = $null
try {
    foreach ($line in Get-Content -LiteralPath $SigningEnv) {
        if ($line -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { continue }
        $name = $matches[1]
        $value = $matches[2].Trim()
        if ($name -notmatch '^(ARLINUX|ARCTRL)_RELEASE_') { continue }
        if ($value.Length -ge 2 -and (($value[0] -eq '"' -and $value[-1] -eq '"') -or
                ($value[0] -eq "'" -and $value[-1] -eq "'"))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        $originalEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $value, 'Process')
    }
    $storePassword = Select-EnvironmentName @('ARLINUX_RELEASE_STORE_PASSWORD', 'ARCTRL_RELEASE_STORE_PASSWORD')
    $keyPassword = Select-EnvironmentName @('ARLINUX_RELEASE_KEY_PASSWORD', 'ARCTRL_RELEASE_KEY_PASSWORD')
    $aliasName = Select-EnvironmentName @('ARLINUX_RELEASE_KEY_ALIAS', 'ARCTRL_RELEASE_KEY_ALIAS')
    $keyAlias = [Environment]::GetEnvironmentVariable($aliasName, 'Process')
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    if (!$sdk) { throw 'ANDROID_HOME or ANDROID_SDK_ROOT is required.' }
    $buildTools = Get-ChildItem -LiteralPath (Join-Path $sdk 'build-tools') -Directory |
        Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
    $zipalign = Join-Path $buildTools.FullName 'zipalign.exe'
    $apksigner = Join-Path $buildTools.FullName 'lib/apksigner.jar'
    $inputApk = (Get-Item -LiteralPath $Apk).FullName
    $store = (Get-Item -LiteralPath $KeyStore).FullName
    $final = [IO.Path]::GetFullPath($Output)
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($final)) | Out-Null
    $aligned = "$final.aligned.tmp"
    $signed = "$final.signed.tmp"
    Run $zipalign '-P' '16' '-f' '4' $inputApk $aligned
    Run 'java' '-Duser.language=en' '-Duser.country=US' '-jar' $apksigner 'sign' '--ks' $store '--ks-key-alias' $keyAlias `
        '--ks-pass' "env:$storePassword" '--key-pass' "env:$keyPassword" `
        '--min-sdk-version' '26' '--v1-signing-enabled' 'true' '--v2-signing-enabled' 'true' `
        '--v3-signing-enabled' 'true' '--v4-signing-enabled' 'false' '--out' $signed $aligned
    # Verify from API 21 so the verifier checks v1 as well as the newer schemes.
    $verification = & java '-Duser.language=en' '-Duser.country=US' -jar $apksigner verify --verbose --print-certs --min-sdk-version 21 $signed 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
    foreach ($required in @('Verified using v1 scheme (JAR signing): true',
            'Verified using v2 scheme (APK Signature Scheme v2): true',
            'Verified using v3 scheme (APK Signature Scheme v3): true', 'Number of signers: 1')) {
        if (-not ($verification -match [regex]::Escape($required))) { throw "Required signature missing: $required" }
    }
    $certificateMatch = [regex]::Match(($verification -join "`n"), '(?im)^(?:Signer #1|V[0-9.]+ Signer): certificate SHA-256 digest:\s*([a-f0-9]+)\s*$')
    if (!$certificateMatch.Success) { throw "Cannot read APK certificate digest: $($verification -join "`n")" }
    $certificate = $certificateMatch.Groups[1].Value.ToLowerInvariant()
    $keyInfo = & keytool '-J-Duser.language=en' '-J-Duser.country=US' -list -v -keystore $store -alias $keyAlias "-storepass:env" $storePassword 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'Cannot verify signing-key certificate.' }
    $expectedMatch = [regex]::Match(($keyInfo -join "`n"), 'SHA256:\s*([A-Fa-f0-9:]+)')
    if (!$expectedMatch.Success) { throw 'Cannot read requested keystore certificate digest.' }
    $expected = $expectedMatch.Groups[1].Value.Replace(':', '').ToLowerInvariant()
    if (!$certificate -or $certificate -ne $expected) { throw 'APK certificate does not match the requested keystore.' }
    Run $zipalign '-c' '-P' '16' '4' $signed
    Move-Item -LiteralPath $signed -Destination $final -Force
    $hash = (Get-FileHash -LiteralPath $final -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $([IO.Path]::GetFileName($final))" | Set-Content -LiteralPath "$final.sha256" -Encoding ascii
    Write-Output "Signed APK: $final"
    Write-Output "APK SHA-256: $hash"
    Write-Output "Certificate SHA-256: $certificate"
} finally {
    foreach ($temporary in @($aligned, $signed)) {
        if ($temporary -and (Test-Path -LiteralPath $temporary)) { Remove-Item -LiteralPath $temporary }
    }
    foreach ($name in $originalEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $originalEnvironment[$name], 'Process')
    }
}
