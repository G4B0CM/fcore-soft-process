#!/bin/sh
# Configura SonarQube para Jenkins en cada arranque (idempotente):
#  1. cambia la clave por defecto de admin a SONAR_ADMIN_PASSWORD
#  2. regenera el token "jenkins" y lo deja en /out/token (Jenkins lo lee por JCasC)
#  3. crea el webhook que avisa a Jenkins el resultado del quality gate
set -eu

SONAR=http://sonarqube:9000
: "${SONAR_ADMIN_PASSWORD:?Falta SONAR_ADMIN_PASSWORD en jenkins/.env}"

echo "Esperando a SonarQube..."
until curl -fs "$SONAR/api/system/status" | grep -q '"status":"UP"'; do sleep 5; done

# 1. Clave de admin (solo si todavía es la de fábrica)
if curl -fs -u admin:admin "$SONAR/api/authentication/validate" | grep -q '"valid":true'; then
  curl -fs -u admin:admin -X POST "$SONAR/api/users/change_password" \
    --data-urlencode "login=admin" \
    --data-urlencode "previousPassword=admin" \
    --data-urlencode "password=$SONAR_ADMIN_PASSWORD"
  echo "Clave de admin actualizada."
fi
AUTH="admin:$SONAR_ADMIN_PASSWORD"

# 2. Token para Jenkins: se conserva mientras siga siendo válido. Regenerarlo en cada
# arranque invalidaba el que Jenkins ya había cargado (JCasC lo lee solo al iniciar).
if [ -s /out/token ] && curl -fs -u "$(cat /out/token):" "$SONAR/api/authentication/validate" | grep -q '"valid":true'; then
  echo "Token de Jenkins vigente: se conserva."
else
  curl -fs -u "$AUTH" -X POST "$SONAR/api/user_tokens/revoke" --data-urlencode "name=jenkins" || true
  rm -f /out/token
  curl -fs -u "$AUTH" -X POST "$SONAR/api/user_tokens/generate" --data-urlencode "name=jenkins" \
    | sed -n 's/.*"token":"\([^"]*\)".*/\1/p' > /out/token
  [ -s /out/token ] || { echo "No se pudo generar el token" >&2; exit 1; }
  chmod 444 /out/token
  echo "Token de Jenkins generado. Si Jenkins ya estaba corriendo, reinícialo: docker restart fcore-jenkins"
fi

# 3. Webhook hacia Jenkins para waitForQualityGate.
# SonarQube bloquea por defecto webhooks a IPs privadas; Jenkins vive en la misma red
# interna de Docker (no expuesta fuera de 127.0.0.1), así que se permite.
curl -fs -u "$AUTH" -X POST "$SONAR/api/settings/set" \
  --data-urlencode "key=sonar.validateWebhooks" --data-urlencode "value=false"
if ! curl -fs -u "$AUTH" "$SONAR/api/webhooks/list" | grep -q '"name":"jenkins"'; then
  curl -fs -u "$AUTH" -X POST "$SONAR/api/webhooks/create" \
    --data-urlencode "name=jenkins" \
    --data-urlencode "url=http://jenkins:8080/sonarqube-webhook/" >/dev/null
  echo "Webhook creado."
fi
echo "SonarQube listo."
