# Crée la clé qui signe les versions publiées. À lancer une seule fois, dans un terminal à soi.
# La perdre empêche toute mise à jour : en garder une copie ailleurs, avec son mot de passe.
$ErrorActionPreference = 'Stop'
$racine = Split-Path $PSScriptRoot
$cle = Join-Path $racine 'planque.jks'
$reglages = Join-Path $racine 'keystore.properties'
if ((Test-Path $cle) -or (Test-Path $reglages)) { throw 'Une cle existe deja.' }

$keytool = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr\bin\keytool.exe'
if (-not (Test-Path $keytool)) { $keytool = 'keytool' }

function Read-Password($texte) {
    $secret = Read-Host $texte -AsSecureString
    [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret))
}
$motDePasse = Read-Password 'Mot de passe de la cle (8 caracteres au moins, lettres et chiffres)'
if ($motDePasse -notmatch '^[A-Za-z0-9]{8,}$') { throw 'Lettres et chiffres seulement, 8 au moins.' }
if ($motDePasse -cne (Read-Password 'Encore une fois')) { throw 'Les deux mots de passe different.' }

# Par une variable : le mot de passe n'apparait pas dans la liste des programmes.
$env:PLANQUE_CLE = $motDePasse
& $keytool -genkeypair -keystore $cle -alias planque -keyalg RSA -keysize 4096 -validity 10000 `
    -dname 'CN=Planque' -storepass:env PLANQUE_CLE -keypass:env PLANQUE_CLE
$resultat = $LASTEXITCODE
Remove-Item Env:PLANQUE_CLE
if ($resultat -ne 0) { throw 'keytool a echoue.' }

$lignes = "storeFile=planque.jks", "storePassword=$motDePasse", "keyAlias=planque", "keyPassword=$motDePasse"
[IO.File]::WriteAllLines($reglages, $lignes)
Write-Host "Cle creee : $cle. Sauvegarde ce fichier et son mot de passe ailleurs que sur ce PC."
