#!/usr/bin/env bash
# Starts the whole University ERP (database + backend + frontend) with Docker.
# Usage: ./start.sh
set -e
cd "$(dirname "$0")"

if ! command -v docker >/dev/null 2>&1; then
  echo "Docker is not installed. Install Docker Desktop from https://www.docker.com/products/docker-desktop/ and run this again."
  exit 1
fi
if ! docker info >/dev/null 2>&1; then
  echo "Docker is installed but not running. Start Docker Desktop, wait until it says it is running, then run this again."
  exit 1
fi

echo "Building and starting the ERP. The first run downloads images and libraries and can take 5 to 10 minutes..."
docker compose up -d --build

echo -n "Waiting for the ERP to be ready"
for i in $(seq 1 90); do
  code=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:3000/api/auth/me || true)
  if [ "$code" = "401" ]; then
    echo
    echo "The ERP is running at http://localhost:3000"
    echo "Sign in with username: admin   password: Admin@123   (change it after signing in)"
    if command -v open >/dev/null 2>&1; then open http://localhost:3000
    elif command -v xdg-open >/dev/null 2>&1; then xdg-open http://localhost:3000 >/dev/null 2>&1 || true; fi
    exit 0
  fi
  echo -n "."
  sleep 2
done
echo
echo "The ERP did not come up within 3 minutes. Recent backend log:"
docker compose logs --tail 40 backend
exit 1
