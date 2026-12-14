#!/usr/bin/env bash
# Stops the University ERP. Your data is kept. To also delete all data: docker compose down -v
cd "$(dirname "$0")"
docker compose down
