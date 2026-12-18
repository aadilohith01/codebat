param(
    [int]$Port = 8080
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

$JavaBin = $null
if (Test-Path "C:\Program Files\Java\latest\jdk-25\bin\javac.exe") {
    $JavaBin = "C:\Program Files\Java\latest\jdk-25\bin"
}
$Javac = if ($JavaBin) { Join-Path $JavaBin "javac.exe" } else { "javac" }
$Java  = if ($JavaBin) { Join-Path $JavaBin "java.exe" } else { "java" }

New-Item -ItemType Directory -Force -Path "$Root\out\main" | Out-Null
$Sources = Get-ChildItem -Path "$Root\src\main\java" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }

Write-Host "Compiling CodeBat Java AI Agent & Chatbot..."
& $Javac -encoding UTF-8 -d "$Root\out\main" $Sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "Starting CodeBat on http://localhost:$Port ..."
& $Java -cp "$Root\out\main" com.codebat.Main --port $Port
