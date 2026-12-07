// Ejecución selectiva: decide qué valida este build según la rama (GitFlow) y los archivos
// cambiados. Devuelve el "contexto" que usan las demás etapas y las notificaciones.
//   main / dev            -> todo (ramas de integración y release)
//   feature/*, PR, etc.   -> solo el módulo que cambió respecto de su rama destino
//   cambios en CI         -> todo (Jenkinsfile o jenkins/ afectan a ambos módulos)
def call(Map opts = [:]) {
    String rama = env.BRANCH_NAME
    boolean integracion = rama in ['main', 'dev']
    def ctx = [
        rama: rama,
        backend: true, frontend: true,
        // next build solo donde se integra código: dev, main y PRs
        frontendBuild: integracion || env.CHANGE_ID != null,
        sonar: integracion,
        empaquetado: rama == 'main',
        motivo: '', repo: repoSlug(), sha: headSha(),
        plan: [:], hechos: [], fallidos: [], inestables: [], imagenes: [],
        gates: false, referencia: null, sonarUrl: null,
    ]

    if (integracion || opts.forzar) {
        ctx.motivo = integracion ? "Rama ${rama}: validación completa" : 'FORZAR_COMPLETO=true: validación completa'
    } else {
        String destino = env.CHANGE_TARGET ?: 'dev'
        try {
            withCredentials([gitUsernamePassword(credentialsId: 'github-pat')]) {
                sh "git fetch --no-tags --quiet origin +refs/heads/${destino}:refs/remotes/origin/${destino}"
            }
            def archivos = sh(returnStdout: true,
                script: "git diff --name-only \$(git merge-base origin/${destino} HEAD) HEAD").readLines().findAll { it }
            boolean ci = archivos.any { it == 'Jenkinsfile' || it.startsWith('jenkins/') }
            ctx.backend = ci || archivos.any { it.startsWith('BE-FCORE/') }
            ctx.frontend = ci || archivos.any { it.startsWith('fe-fcore/') }
            ctx.motivo = "${archivos.size()} archivo(s) cambiados respecto de ${destino}" +
                         (ci ? ' (incluye CI: se valida todo)' : '')
        } catch (e) {
            echo "No se pudo calcular el diff contra ${destino}: ${e.message}"
            ctx.motivo = "Sin diff contra ${destino}: validación completa"
        }
    }

    // Pasos que debe completar cada módulo para considerarlo exitoso (estado en GitHub)
    if (ctx.backend) ctx.plan.backend = ['install', 'flake8', 'pytest']
    if (ctx.frontend) ctx.plan.frontend = ['install', 'eslint', 'tsc'] + (ctx.frontendBuild ? ['build'] : [])

    configurarReferencia(ctx)

    echo """Plan del build (${rama}):
  motivo      : ${ctx.motivo}
  backend     : ${ctx.backend ? ctx.plan.backend.join(' → ') : 'omitido (sin cambios)'}
  frontend    : ${ctx.frontend ? ctx.plan.frontend.join(' → ') : 'omitido (sin cambios)'}
  sonarqube   : ${ctx.sonar ? 'sí' : 'no (solo dev/main)'}
  empaquetado : ${ctx.empaquetado ? 'sí' : 'no (solo main)'}
  quality gate: ${ctx.gates ? "issues nuevos respecto de ${ctx.referencia}" : 'solo reporte (sin build de referencia)'}"""
    return ctx
}

// Build de referencia para que warnings-ng distinga issues nuevos de la deuda heredada:
// feature/* -> dev, PR -> su destino, dev -> main, main -> su build anterior.
private void configurarReferencia(Map ctx) {
    String carpeta = env.JOB_NAME.substring(0, env.JOB_NAME.lastIndexOf('/'))
    String destino = env.CHANGE_TARGET ?: (ctx.rama == 'main' ? 'main' : ctx.rama == 'dev' ? 'main' : 'dev')
    String job = "${carpeta}/${destino}"
    Integer numero = ultimoBuild(job)
    if (numero) {
        discoverGitReferenceBuild(referenceJob: job)
        ctx.gates = true
        ctx.referencia = "${job} #${numero}".toString()
    }
}

@NonCPS
private Integer ultimoBuild(String job) {
    return jenkins.model.Jenkins.get().getItemByFullName(job)?.lastCompletedBuild?.number
}

// owner/repo a partir de la URL del remoto
private String repoSlug() {
    String url = sh(returnStdout: true, script: 'git config --get remote.origin.url').trim()
    return url.replaceAll(/^.*github\.com[\/:]/, '').replaceAll(/\.git$/, '')
}

// SHA que GitHub conoce: en un PR, Jenkins construye un merge local, así que se usa la cabeza del PR
private String headSha() {
    if (env.CHANGE_ID) {
        return sh(returnStdout: true, script: """
            git rev-parse --verify --quiet refs/remotes/origin/PR-${env.CHANGE_ID} \
              || git rev-parse --verify --quiet HEAD^2 \
              || git rev-parse HEAD""").trim().readLines()[0]
    }
    return sh(returnStdout: true, script: 'git rev-parse HEAD').trim()
}
