@echo off
rem Double-click to install or upgrade One Inbox (keep this file next to the .msix and .cer files).
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0Install-OneInbox.ps1"
pause
