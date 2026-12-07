// Pasos reutilizables del frontend Next.js (fe-fcore).

void install(Map ctx) {
    dir('fe-fcore') { ciCache.nodeModules() }
}

// ESLint 9 ya no trae formato checkstyle: el JSON se convierte al formato nativo de
// warnings-ng con un script que vive en resources/ de la librería.
void lint(Map ctx) {
    dir('fe-fcore') {
        writeFile file: 'reports/eslint-a-warnings.js', text: libraryResource('fcore/eslint-a-warnings.js')
        sh label: 'ESLint', script: '''
            set +e
            npx eslint . -f json -o reports/eslint.json
            rc=$?
            set -e
            [ "$rc" -le 1 ] || { echo "ESLint terminó con error interno ($rc)"; exit "$rc"; }
            node reports/eslint-a-warnings.js reports/eslint.json reports/eslint-issues.json
        '''
    }
    recordIssues(id: 'eslint', name: 'ESLint (frontend)', skipBlames: true,
                 tools: [issues(id: 'eslint-native', name: 'ESLint', pattern: 'fe-fcore/reports/eslint-issues.json')],
                 qualityGates: ctx.gates ? [[threshold: 1, type: 'NEW', criticality: 'UNSTABLE']] : [])
    // El quality gate marca UNSTABLE el build; aquí se atribuye al módulo correcto
    if (ctx.gates && issuesNuevos('eslint') > 0 && !('frontend' in ctx.inestables)) ctx.inestables << 'frontend'
}

// Chequeo de tipos estricto: hoy compila limpio, así que cualquier error rompe el build
void typecheck(Map ctx) {
    dir('fe-fcore') { sh label: 'TypeScript (tsc --noEmit)', script: 'npx tsc --noEmit' }
}

void build(Map ctx) {
    dir('fe-fcore') {
        ciCache.restaurarNext()
        sh label: 'next build', script: 'NEXT_PUBLIC_API_BASE_URL=http://localhost:8000 npm run build'
        ciCache.guardarNext()
    }
}
