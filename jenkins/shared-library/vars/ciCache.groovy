// Cache entre builds y ramas, guardada en $CI_CACHE (volumen jenkins_home).
// La clave es el hash del archivo de dependencias: si no cambia, no se reinstala nada.

// venv de Python por hash de requirements + versión de Python. Devuelve la ruta del venv.
// Se usa en su lugar con "<venv>/bin/python -m ...", sin copiarlo al workspace.
String pythonVenv(String requirements, String extras = '') {
    return sh(returnStdout: true, label: 'Cache: venv de Python', script: """#!/bin/bash
        set -euo pipefail
        KEY=\$( { python3 --version; cat ${requirements}; echo '${extras}'; } | sha256sum | cut -c1-16 )
        VENV="\$CI_CACHE/venv/\$KEY"
        if [ -x "\$VENV/bin/python" ]; then
            echo "CACHE HIT  venv \$KEY: dependencias reutilizadas" >&2
        else
            echo "CACHE MISS venv \$KEY: instalando dependencias" >&2
            mkdir -p "\$CI_CACHE/venv"
            TMP="\$VENV.tmp.\$\$"
            python3 -m venv "\$TMP"
            "\$TMP/bin/python" -m pip install --quiet -r ${requirements} ${extras} >&2
            # Publicación atómica: si otro build lo creó en paralelo, se descarta el propio
            mv -T "\$TMP" "\$VENV" 2>/dev/null || rm -rf "\$TMP"
        fi
        echo "\$VENV"
    """).trim()
}

// node_modules por hash de package-lock + versión de Node. Se restaura con hardlinks
// (cp -al): misma partición, así que es casi instantáneo y no duplica espacio.
void nodeModules() {
    sh label: 'Cache: node_modules', script: '''#!/bin/bash
        set -euo pipefail
        KEY=$( { node --version; cat package-lock.json; } | sha256sum | cut -c1-16 )
        NM="$CI_CACHE/node_modules/$KEY"
        if [ -d "$NM" ]; then
            echo "CACHE HIT  node_modules $KEY: dependencias reutilizadas"
            rm -rf node_modules && cp -al "$NM" node_modules
        else
            echo "CACHE MISS node_modules $KEY: npm ci"
            npm ci --prefer-offline --no-audit --no-fund
            mkdir -p "$CI_CACHE/node_modules"
            TMP="$NM.tmp.$$"
            cp -al node_modules "$TMP" && { mv -T "$TMP" "$NM" 2>/dev/null || rm -rf "$TMP"; }
        fi
    '''
}

// Cache incremental de Next.js (.next/cache), compartida entre ramas
void restaurarNext() {
    sh label: 'Cache: restaurar .next/cache', script: '''
        if [ -d "$CI_CACHE/next" ]; then
            echo "CACHE HIT  .next/cache"; mkdir -p .next && rm -rf .next/cache && cp -a "$CI_CACHE/next" .next/cache
        else
            echo "CACHE MISS .next/cache"
        fi
    '''
}

void guardarNext() {
    sh label: 'Cache: guardar .next/cache', script: '''
        if [ -d .next/cache ]; then
            TMP="$CI_CACHE/next.tmp.$$"; mkdir -p "$CI_CACHE"
            cp -a .next/cache "$TMP" && rm -rf "$CI_CACHE/next" && mv -T "$TMP" "$CI_CACHE/next"
        fi
    '''
}
