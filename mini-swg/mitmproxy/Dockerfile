FROM mitmproxy/mitmproxy:latest

# Install additional Python packages
RUN pip install --no-cache-dir requests

# Create directories
RUN mkdir -p /home/mitmproxy/.mitmproxy /scripts /ca

# Copy scripts
COPY scripts/ /scripts/
COPY config.yaml /home/mitmproxy/.mitmproxy/config.yaml

# Generate CA certificate on startup
COPY entrypoint.sh /entrypoint.sh
RUN chmod +x /entrypoint.sh

# Expose ports
EXPOSE 8080 8081

ENTRYPOINT ["/entrypoint.sh"]
