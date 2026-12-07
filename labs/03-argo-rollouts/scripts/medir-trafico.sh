#!/usr/bin/env bash
# Mide cómo se reparte el tráfico real entre versiones a través del Ingress NGINX.
# Hace N peticiones a /color (cada versión responde con su color) y cuenta respuestas
# por versión y por código HTTP. Corre dentro de la red de Docker de Minikube para
# llegar al Ingress del nodo sin túneles.
#
# Uso: scripts/medir-trafico.sh <host> [peticiones] [intervalo_s]
#   scripts/medir-trafico.sh canary.fcore.test 200
#   scripts/medir-trafico.sh preview.bluegreen.fcore.test 50
#   scripts/medir-trafico.sh bluegreen.fcore.test 300 0.1   # ~30 s: medir durante un cambio
set -euo pipefail

HOST="${1:?Indica el host del Ingress, por ejemplo canary.fcore.test}"
N="${2:-200}"
PAUSA="${3:-0}"
NODO="$(minikube ip)"
RED="${MINIKUBE_NETWORK:-minikube}"

echo "Host: ${HOST} · ${N} peticiones (cada ${PAUSA} s) · nodo ${NODO}"
docker run --rm --quiet --network "${RED}" curlimages/curl:8.11.1 sh -c '
  i=0
  while [ "$i" -lt "$2" ]; do
    curl -s -o /tmp/r -w "%{http_code}" -H "Host: $1" "http://$3/color" > /tmp/c
    printf "%s %s\n" "$(cat /tmp/c)" "$(tr -d "\"" < /tmp/r | tr -c "a-z-" " " | awk "{print \$1}")"
    i=$((i+1))
    sleep "$4"
  done' _ "${HOST}" "${N}" "${NODO}" "${PAUSA}" \
| awk -v n="${N}" '
  { if ($1 == 200) color[$2]++; else err[$1]++ }
  END {
    for (c in color) printf "  %-10s %4d  (%5.1f %%)\n", c, color[c], 100*color[c]/n
    for (e in err)   printf "  HTTP %-5s %4d  (%5.1f %%)  <- errores\n", e, err[e], 100*err[e]/n
  }' | sort
