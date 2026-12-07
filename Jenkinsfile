// Pipeline CI de FCORE (job Multibranch, estrategia GitFlow).
//   feature/*, bug-fix/*, refactor/*  -> build + lint + tests del módulo que cambió
//   PR hacia dev/main                 -> + next build + quality gate de issues nuevos
//   dev                               -> todo + SonarQube
//   main                              -> todo + SonarQube + imágenes Docker
// La lógica vive en la Shared Library fcore-lib (jenkins/shared-library). Se carga la
// versión de la misma rama, así un cambio en la librería se prueba antes de llegar a main.
library "fcore-lib@${env.CHANGE_BRANCH ?: env.BRANCH_NAME}"

def ctx = [:]

pipeline {
    agent any

    options {
        timestamps()
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '15'))
        // Un push nuevo a la misma rama cancela el build anterior: no se gasta tiempo en commits viejos
        disableConcurrentBuilds(abortPrevious: true)
        // Menos escrituras a disco por paso: pipelines más rápidos
        durabilityHint('PERFORMANCE_OPTIMIZED')
    }

    parameters {
        booleanParam(name: 'FORZAR_COMPLETO', defaultValue: false,
                     description: 'Valida backend y frontend aunque no hayan cambiado.')
        booleanParam(name: 'SIMULAR_FALLO', defaultValue: false,
                     description: 'Fuerza un fallo en los tests del backend para demostrar la notificación de error.')
    }

    environment {
        PIP_CACHE_DIR = "${env.CI_CACHE}/pip"
        npm_config_cache = "${env.CI_CACHE}/npm"
        NEXT_TELEMETRY_DISABLED = '1'
    }

    stages {
        stage('Preparación') {
            steps {
                script {
                    ctx = fcoreContext(forzar: params.FORZAR_COMPLETO)
                    githubStatus.inicio(ctx)
                }
            }
        }

        // Ejecución paralela, nivel 1: backend ‖ frontend
        stage('Dependencias') {
            parallel {
                stage('Backend · venv (cache)') {
                    when { expression { ctx.backend } }
                    steps { script { fcoreModulo(ctx, 'backend', 'install') { fcoreBackend.install(ctx) } } }
                }
                stage('Frontend · node_modules (cache)') {
                    when { expression { ctx.frontend } }
                    steps { script { fcoreModulo(ctx, 'frontend', 'install') { fcoreFrontend.install(ctx) } } }
                }
            }
        }

        // Ejecución paralela, nivel 2: lint ‖ tests de cada módulo, las 4 a la vez
        stage('Calidad y tests') {
            parallel {
                stage('Backend · flake8') {
                    when { expression { ctx.backend } }
                    steps { script { fcoreModulo(ctx, 'backend', 'flake8') { fcoreBackend.lint(ctx) } } }
                }
                stage('Backend · pytest') {
                    when { expression { ctx.backend } }
                    steps { script { fcoreModulo(ctx, 'backend', 'pytest') { fcoreBackend.test(ctx) } } }
                }
                stage('Frontend · ESLint') {
                    when { expression { ctx.frontend } }
                    steps { script { fcoreModulo(ctx, 'frontend', 'eslint') { fcoreFrontend.lint(ctx) } } }
                }
                stage('Frontend · TypeScript') {
                    when { expression { ctx.frontend } }
                    steps { script { fcoreModulo(ctx, 'frontend', 'tsc') { fcoreFrontend.typecheck(ctx) } } }
                }
            }
        }

        stage('Build frontend') {
            when {
                allOf {
                    expression { ctx.frontend }
                    anyOf { branch 'main'; branch 'dev'; changeRequest() }
                }
            }
            steps { script { fcoreModulo(ctx, 'frontend', 'build') { fcoreFrontend.build(ctx) } } }
        }

        stage('SonarQube') {
            // beforeOptions: decidir antes de pedir el lock; si no, las ramas que no
            // analizan igual esperan en cola a que dev/main liberen SonarQube
            when {
                beforeOptions true
                anyOf { branch 'main'; branch 'dev' }
            }
            // Un análisis a la vez: dos en paralelo agotan la memoria de SonarQube
            options { lock('sonarqube') }
            steps { script { fcoreSonar.analizar(ctx) } }
        }

        stage('Empaquetado Docker') {
            when { branch 'main' }
            parallel {
                stage('Imagen backend') {
                    steps { script { fcoreDocker.imagen(ctx, 'fcore-backend', 'BE-FCORE') } }
                }
                stage('Imagen frontend') {
                    steps {
                        script {
                            fcoreDocker.imagen(ctx, 'fcore-frontend', 'fe-fcore',
                                               [NEXT_PUBLIC_API_BASE_URL: 'http://localhost:8000'])
                        }
                    }
                }
            }
        }
    }

    post {
        // Siempre: estados finales en GitHub (✔/✖ por módulo, SonarQube y pipeline)
        always { script { githubStatus.resultados(ctx) } }
        success { script { notificar(ctx) } }
        unstable { script { notificar(ctx) } }
        failure { script { notificar(ctx) } }
        aborted { script { notificar(ctx) } }
        // Limpieza: solo reportes; el checkout y node_modules se reutilizan en el próximo build
        cleanup { cleanWs(deleteDirs: true, notFailBuild: true, patterns: [[pattern: '**/reports/**', type: 'INCLUDE']]) }
    }
}
