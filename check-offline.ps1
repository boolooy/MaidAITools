param([string]$Only='*Check')
$ErrorActionPreference='Stop'
$s=$PSScriptRoot
$j="$env:APPDATA\.minecraft\runtime\java-runtime-delta\bin"
$t=Join-Path $env:LOCALAPPDATA 'Temp\opencode\maid-checks'
New-Item -ItemType Directory -Force $t|Out-Null
$argsFile=[IO.File]::ReadAllLines("$s\build\javac.args")
$deps=$argsFile[[array]::IndexOf($argsFile,'-classpath')+1].Trim('"').Split(';')|Where-Object {$_ -match '/mc.jar$|brigadier-1.3|datafixerupper-8|guava-32|fastutil-8.5.12|log4j-.*2.22.1|slf4j-api-2.0.9|gson-2.10.1|logging-1.2.7|commons-lang3-3.14|joml-1|authlib-6.0.55|netty-(buffer|common)-4.1.97|failureaccess'}
$cp="$s\build\classes;$t;"+($deps -join ';')
$tests=@(Get-ChildItem "$s\src\test" -Recurse -Filter '*.java'|Where-Object {$_.BaseName -like $Only})
if(!$tests.Count){throw 'No tests selected'}
& "$j\javac.exe" -proc:none -encoding UTF-8 -cp $cp -d $t $tests.FullName
if($LASTEXITCODE){throw 'Test compilation failed'}
foreach($test in $tests){
    & "$j\java.exe" -ea -cp $cp "com.miao.maidtools.$($test.BaseName)"|Select-Object -Last 1
    if($LASTEXITCODE){throw $test.BaseName}
}
