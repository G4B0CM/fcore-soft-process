// Análisis en SonarQube + espera del quality gate (llega por el webhook que crea sonar-init).
// SonarQube Community no analiza ramas: se usa un proyecto por rama (fcore-dev, fcore-main).
void analizar(Map ctx) {
    String clave = "fcore-${ctx.rama}".replaceAll(/[^A-Za-z0-9_.:-]/, '_')
    String scanner = tool 'sonar-scanner'
    withSonarQubeEnv('sonarqube') {
        sh label: 'sonar-scanner', script: "${scanner}/bin/sonar-scanner " +
            "-Dsonar.projectKey=${clave} -Dsonar.projectName='FCORE (${ctx.rama})' -Dsonar.projectVersion=${ctx.sha.take(8)}"
    }
    ctx.sonarUrl = "http://localhost:9000/dashboard?id=${clave}".toString()
    timeout(time: 5, unit: 'MINUTES') {
        def qg = waitForQualityGate()
        ctx.sonarGate = qg.status
        if (qg.status != 'OK') {
            unstable("Quality gate de SonarQube: ${qg.status}")
        }
    }
}
