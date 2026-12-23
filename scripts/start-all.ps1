# 一键启动 学生档案管理系统（OCR 服务 + 后端 JDK 25 + 前端 Vite）
$ErrorActionPreference = 'Stop'
$root = 'D:\develop\java\archives-management'
$env:TEMP = 'D:\agy\temp'
$env:TMP = 'D:\agy\temp'
$env:JAVA_HOME = 'D:\develop\java\jdk'
$env:PATH = "D:\develop\java\jdk\bin;$env:PATH"
$env:npm_config_cache = 'D:\npm-cache'

Write-Host '=== 1/4 检查 MySQL80 服务 ===' -ForegroundColor Cyan
$mysql = Get-Service MySQL80 -ErrorAction SilentlyContinue
if (-not $mysql -or $mysql.Status -ne 'Running') {
    Write-Host '[警告] MySQL80 服务未运行，请先启动 MySQL80 并确认已创建数据库与 application-local.yml。' -ForegroundColor Yellow
} else {
    Write-Host '[OK] MySQL80 运行中' -ForegroundColor Green
}

if (-not (Test-Path "$root\backend\src\main\resources\application-local.yml")) {
    Write-Host '[提示] 未找到 backend\src\main\resources\application-local.yml，请先复制 application-local.yml.example 并填入 MySQL 密码！' -ForegroundColor Yellow
}

Write-Host '=== 2/4 启动 RapidOCR 服务 (127.0.0.1:8009) ===' -ForegroundColor Cyan
Start-Process -FilePath "$root\ocr-service\.venv\Scripts\python.exe" `
    -ArgumentList 'main.py' `
    -WorkingDirectory "$root\ocr-service" `
    -WindowStyle Minimized

Write-Host '=== 3/4 启动 Spring Boot 后端 (localhost:8080, JDK 25) ===' -ForegroundColor Cyan
$jar = "$root\backend\target\archives-backend-1.0.0.jar"
if (-not (Test-Path $jar)) {
    throw "未找到后端 Jar: $jar，请先执行 mvn package"
}
Start-Process -FilePath 'D:\develop\java\jdk\bin\java.exe' `
    -ArgumentList @('-jar', $jar, "--spring.config.additional-location=file:$root\backend\src\main\resources\application-local.yml") `
    -WorkingDirectory "$root\backend" `
    -WindowStyle Minimized

Write-Host '=== 4/4 启动 Vue 3 前端 (localhost:5173) ===' -ForegroundColor Cyan
Start-Process -FilePath 'powershell.exe' `
    -ArgumentList @('-NoExit', '-Command', "Set-Location '$root\frontend'; npm run dev") `
    -WindowStyle Normal

Write-Host "`n启动命令已发出：前端 http://localhost:5173 | 后端 http://localhost:8080 | OCR http://127.0.0.1:8009/health" -ForegroundColor Green
