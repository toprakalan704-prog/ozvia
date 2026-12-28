#!/bin/sh
# Builds Ozvia.exe on Windows (Git Bash), macOS or Linux. Needs only Go 1.27+.
set -e
cd "$(dirname "$0")"
go vet ./... && go test ./...
mkdir -p ../dist
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-H windowsgui -s -w -buildid=" -o ../dist/Ozvia.exe .
echo "dist/Ozvia.exe"
