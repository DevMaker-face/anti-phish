#!/bin/bash
# Cross-compilation build script for Anti-Phish DNS Proxy

set -e

APP_NAME="antiphish-dns"
VERSION="1.0.0"
BUILD_DIR="dist"
LDFLAGS="-s -w -X main.Version=$VERSION"

# Platforms to build for
PLATFORMS=(
    "linux/amd64"
    "linux/arm64"
    "linux/armv7"
    "darwin/amd64"
    "darwin/arm64"
    "windows/amd64"
    "windows/arm64"
)

mkdir -p "$BUILD_DIR"

echo "Building $APP_NAME v$VERSION for all platforms..."

for platform in "${PLATFORMS[@]}"; do
    GOOS="${platform%/*}"
    GOARCH="${platform#*/}"
    
    output_name="$APP_NAME"
    if [ "$GOOS" = "windows" ]; then
        output_name="$APP_NAME.exe"
    fi
    
    output_path="$BUILD_DIR/${APP_NAME}_${GOOS}_${GOARCH}"
    if [ "$GOOS" = "windows" ]; then
        output_path="${output_path}.exe"
    fi
    
    echo "Building for $GOOS/$GOARCH..."
    CGO_ENABLED=0 GOOS=$GOOS GOARCH=$GOARCH go build -ldflags="$LDFLAGS" -o "$output_path" ./cmd
    
    if [ $? -eq 0 ]; then
        echo "  ✓ $output_path"
    else
        echo "  ✗ Failed"
        exit 1
    fi
done

# Create checksums
echo "Generating checksums..."
cd "$BUILD_DIR"
sha256sum * > checksums.txt
cd ..

echo ""
echo "Build complete! Binaries in $BUILD_DIR:"
ls -la "$BUILD_DIR"/

echo ""
echo "To create a release:"
echo "  1. Tag: git tag v$VERSION"
echo "  2. Push: git push origin v$VERSION"
echo "  3. Upload $BUILD_DIR/* to GitHub Release"
