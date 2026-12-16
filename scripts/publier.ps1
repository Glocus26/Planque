# Construit l'APK signé de la version indiquée dans app/build.gradle.kts et la publie sur GitHub.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
if (-not (Test-Path 'keystore.properties')) { throw 'Lance d''abord scripts/creer-cle.ps1.' }
if (git status --porcelain) { throw 'Des changements ne sont pas enregistres.' }
git fetch -q
if ($LASTEXITCODE -ne 0) { throw 'GitHub ne repond pas.' }
if ((git rev-parse HEAD) -ne (git rev-parse '@{u}')) { throw 'Le dernier commit n''est pas pousse.' }

$version = [regex]::Match((Get-Content app/build.gradle.kts -Raw), 'versionName = "([^"]+)"').Groups[1].Value
./gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { throw 'La construction a echoue.' }
$apk = "app/build/outputs/apk/release/planque-$version.apk"
Copy-Item app/build/outputs/apk/release/app-release.apk $apk -Force
gh release create "v$version" $apk --title "Planque $version" --generate-notes
if ($LASTEXITCODE -ne 0) { throw 'La publication a echoue.' }
