#!/usr/bin/env bash
set -euo pipefail

# DoomChat Zero-Server Hybrid Tor P2P helper for Termux.
# Runs ONLY local Tor (SOCKS5 + Onion Service) pointing straight to DoomChat on 127.0.0.1:45690.
# Zero central server, zero chat storage outside DoomChat.

TOR_DIR="${HOME}/.doomchat_tor"
HS_DIR="${TOR_DIR}/hs"
DATA_DIR="${TOR_DIR}/data"
TORRC="${TOR_DIR}/torrc"
SOCKS_PORT="${TOR_SOCKS_PORT:-9050}"
LISTEN_PORT="${TOR_LISTEN_PORT:-45690}"

if ! command -v tor >/dev/null 2>&1; then
  echo "Tor is not installed yet."
  echo "Install it manually in Termux with: pkg install tor"
  exit 1
fi

mkdir -p "${HS_DIR}" "${DATA_DIR}"
chmod 700 "${TOR_DIR}" "${HS_DIR}" "${DATA_DIR}"

cat > "${TORRC}" <<EOF
SocksPort 127.0.0.1:${SOCKS_PORT}
DataDirectory ${DATA_DIR}
HiddenServiceDir ${HS_DIR}
HiddenServiceVersion 3
HiddenServicePort ${LISTEN_PORT} 127.0.0.1:${LISTEN_PORT}
Log notice stdout
EOF

if command -v termux-wake-lock >/dev/null 2>&1; then
  termux-wake-lock || true
fi

echo "Starting DoomChat local Tor node (SOCKS5 127.0.0.1:${SOCKS_PORT} -> app 127.0.0.1:${LISTEN_PORT})..."
echo "Keep this Termux session running in the background while using Online/Hybrid mode."
echo

(
  for _ in $(seq 1 30); do
    if [ -s "${HS_DIR}/hostname" ]; then
      ONION="$(tr -d '[:space:]' < "${HS_DIR}/hostname")"
      echo "========================================================="
      echo "  YOUR DOOMCHAT .ONION ADDRESS:"
      echo "  ${ONION}:${LISTEN_PORT}"
      echo "  Paste this into DoomChat -> Settings -> Hybrid / Tor P2P"
      echo "========================================================="
      exit 0
    fi
    sleep 1
  done
) &

exec tor -f "${TORRC}"
