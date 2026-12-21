#!/bin/sh
# LexaVault's Linux service (lexavault.service, ExecStartPost): waits until this server takes requests, so that
# "systemctl start lexavault" returns only then. systemd ends the wait at TimeoutStartSec, or when the server stops.
# Reads SERVER_PORT and SECUREDOC_SERVER_ADDRESS from the service's own settings; prints no setting's value.
port="${SERVER_PORT:-8080}"
address="${SECUREDOC_SERVER_ADDRESS:-127.0.0.1}"
case "$address" in 0.0.0.0|::|'[::]'|'') address=127.0.0.1 ;; esac
case "$address" in *:*) address="[$address]" ;; esac
url="http://$address:$port/actuator/health/readiness"
while :; do
  code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$url" 2>/dev/null)"
  [ "$code" = 200 ] && exit 0
  sleep 2
done
