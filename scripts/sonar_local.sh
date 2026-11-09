#!/usr/bin/env bash
# Starts a throwaway SonarQube on this machine, analyses the project and prints the dashboard link.
# Local only: the container and its data disappear with `docker rm -f sonar`. Needs Docker.
# Usage: scripts/sonar_local.sh        (about 3 minutes the first time)
set -euo pipefail
cd "$(dirname "$0")/.."

NAME=sonar
if ! docker ps --format '{{.Names}}' | grep -qx "$NAME"; then
  docker rm -f "$NAME" > /dev/null 2>&1 || true
  # The bootstrap checks are disabled so it also starts on a laptop; anonymous reading lets you open the page.
  docker run -d --name "$NAME" -p 9000:9000 \
    -e SONAR_ES_BOOTSTRAP_CHECKS_DISABLE=true -e SONAR_FORCEAUTHENTICATION=false \
    sonarqube:community > /dev/null
fi

echo "Waiting for SonarQube to start..."
until [ "$(curl -s localhost:9000/api/system/status | python3 -c 'import sys,json; print(json.load(sys.stdin)["status"])' 2>/dev/null || true)" = "UP" ]; do
  sleep 5
done

# A random admin password for this throwaway instance (the default one must be changed on first use).
PASSWORD="$(openssl rand -hex 8)Aa1!"
curl -s -u admin:admin -X POST localhost:9000/api/users/change_password \
  -d "login=admin&previousPassword=admin&password=$PASSWORD" > /dev/null || true
TOKEN="$(curl -s -u "admin:$PASSWORD" -X POST localhost:9000/api/user_tokens/generate -d "name=local-$(date +%s)" \
  | python3 -c 'import sys,json; print(json.load(sys.stdin)["token"])' 2>/dev/null || true)"
if [ -z "$TOKEN" ]; then
  echo "Could not create a token (the instance already has another admin password?). Remove it with: docker rm -f $NAME" >&2
  exit 1
fi

./mvnw -B verify sonar:sonar -Dsonar.host.url=http://localhost:9000 -Dsonar.token="$TOKEN"
echo
echo "Dashboard: http://localhost:9000/dashboard?id=sensitive-data-service&codeScope=overall"
