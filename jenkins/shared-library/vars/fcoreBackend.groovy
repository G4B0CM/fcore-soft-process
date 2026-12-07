// Pasos reutilizables del backend Python (BE-FCORE).

void install(Map ctx) {
    dir('BE-FCORE') {
        ctx.venv = ciCache.pythonVenv('requirements.txt', 'pytest-cov flake8')
    }
}

// Errores graves (sintaxis, nombres sin definir) rompen el build; el estilo completo se
// publica en warnings-ng y lo evalúa el quality gate de issues nuevos.
void lint(Map ctx) {
    dir('BE-FCORE') {
        sh 'mkdir -p reports'
        sh label: 'flake8: errores graves', script: "${ctx.venv}/bin/python -m flake8 --select=E9,F63,F7,F82 --show-source fcore tests"
        sh label: 'flake8: estilo completo', script: "${ctx.venv}/bin/python -m flake8 --exit-zero " +
            "--format='BE-FCORE/%(path)s:%(row)d:%(col)d: %(code)s %(text)s' --output-file=reports/flake8.txt fcore tests"
    }
    recordIssues(id: 'flake8', name: 'flake8 (backend)', skipBlames: true,
                 tools: [flake8(pattern: 'BE-FCORE/reports/flake8.txt')],
                 qualityGates: ctx.gates ? [[threshold: 1, type: 'NEW', criticality: 'UNSTABLE']] : [])
    // El quality gate marca UNSTABLE el build; aquí se atribuye al módulo correcto
    if (ctx.gates && issuesNuevos('flake8') > 0 && !('backend' in ctx.inestables)) ctx.inestables << 'backend'
}

void test(Map ctx) {
    try {
        dir('BE-FCORE') {
            sh label: 'pytest + cobertura', script: """
                mkdir -p reports
                SECRET_KEY=jenkins-test-key ALGORITHM=HS256 PYTHONPATH=. ${ctx.venv}/bin/python -m pytest tests -q \
                    -p no:cacheprovider --junitxml=reports/junit.xml \
                    --cov=fcore --cov-report=term --cov-report=xml:reports/coverage.xml --cov-fail-under=70
            """
        }
    } finally {
        junit allowEmptyResults: true, testResults: 'BE-FCORE/reports/junit.xml'
        if (fileExists('BE-FCORE/reports/coverage.xml')) {
            recordCoverage(id: 'coverage-backend', name: 'Cobertura backend',
                           tools: [[parser: 'COBERTURA', pattern: 'BE-FCORE/reports/coverage.xml']],
                           sourceDirectories: [[path: 'BE-FCORE']])
        }
    }
    if (params.SIMULAR_FALLO) {
        error('Fallo simulado (SIMULAR_FALLO=true) para demostrar la notificación de error.')
    }
}
