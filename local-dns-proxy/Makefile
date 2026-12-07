.PHONY: build build-all test install uninstall clean release

APP_NAME=antiphish-dns
VERSION=1.0.0
BUILD_DIR=dist
LDFLAGS=-ldflags="-s -w -X main.Version=$(VERSION)"

# Default target
all: build

# Build for current platform
build:
	go build $(LDFLAGS) -o $(APP_NAME) ./cmd

# Cross-compile for all platforms
build-all:
	./scripts/build.sh

# Run tests
test:
	go test -v ./...

# Run integration test (requires running proxy)
test-integration:
	./scripts/test.sh

# Install locally (dev)
install: build
	sudo cp $(APP_NAME) /usr/local/bin/
	mkdir -p ~/.config/$(APP_NAME)
	cp configs/config.yaml ~/.config/$(APP_NAME)/config.yaml

# Install as service
install-service: install
	sudo $(APP_NAME) -install

# Uninstall service
uninstall:
	sudo $(APP_NAME) -uninstall 2>/dev/null || true
	sudo rm -f /usr/local/bin/$(APP_NAME)
	sudo rm -rf /etc/systemd/system/$(APP_NAME).service
	sudo rm -rf /Library/LaunchDaemons/com.antiphish.dns.plist

# Clean build artifacts
clean:
	rm -f $(APP_NAME)
	rm -rf $(BUILD_DIR)

# Create release archives
release: build-all
	cd $(BUILD_DIR) && \
	for f in *; do \
		if [[ "$$f" != "checksums.txt" ]]; then \
			tar -czf "$$f.tar.gz" "$$f"; \
		fi; \
	done

# Run in foreground (dev)
run:
	go run ./cmd

# Run with test config
run-test:
	go run ./cmd -test

# Show help
help:
	@echo "Available targets:"
	@echo "  build         - Build for current platform"
	@echo "  build-all     - Cross-compile for all platforms"
	@echo "  test          - Run unit tests"
	@echo "  test-integration - Run integration tests (requires running proxy)"
	@echo "  install       - Install binary and config locally"
	@echo "  install-service - Install as system service"
	@echo "  uninstall     - Remove service and binary"
	@echo "  clean         - Clean build artifacts"
	@echo "  release       - Create release archives"
	@echo "  run           - Run in foreground (dev)"
	@echo "  run-test      - Test config and exit"
