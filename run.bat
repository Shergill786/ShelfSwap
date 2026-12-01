@echo off
javac -d out -sourcepath src src\bookexchange\Main.java
if errorlevel 1 (
  echo Compile failed. Check that Java JDK 11 or newer is installed.
  pause
  exit /b 1
)
java -cp out bookexchange.Main
pause
