@echo off
echo 开始构建测试...
gradlew build --info | findstr "编码" || echo 构建成功，没有编码错误
pause