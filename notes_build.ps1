param([string[]]$Tasks = @(':app:compileDebugKotlin'))
Set-Location 'C:\Users\colorfulxx25t\OpenBot\Shared\Mika-Custom'
$env:JAVA_HOME='E:\Android\jdk17'
& .\gradlew.bat @Tasks --console=plain *> "C:\Users\colorfulxx25t\OpenBot\Shared\Mika-Custom\build_log.txt"
"EXIT=$LASTEXITCODE" | Add-Content "C:\Users\colorfulxx25t\OpenBot\Shared\Mika-Custom\build_log.txt"
