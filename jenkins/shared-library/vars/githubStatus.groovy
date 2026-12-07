// Notificación a GitHub: estados de commit (aparecen como ✔ / ✖ / • junto al commit y en el PR).
// Contextos: fcore/pipeline, fcore/backend, fcore/frontend, fcore/sonarqube.
// Requiere que el PAT tenga "Commit statuses: Read and write"; si no, avisa y no rompe el build.

// githubStatus(ctx: ctx, context: 'fcore/backend', state: 'pending', description: '...')
def call(Map a) {
    Map ctx = a.ctx
    if (!ctx?.sha || !ctx?.repo) {
        echo "githubStatus: sin SHA o repositorio, se omite ${a.context}"
        return
    }
    writeFile file: '.github-status.json', text: groovy.json.JsonOutput.toJson([
        state: a.state, context: a.context, target_url: env.BUILD_URL,
        description: (a.description ?: '').take(140),
    ])
    withCredentials([usernamePassword(credentialsId: 'github-pat', usernameVariable: 'GH_USER', passwordVariable: 'GH_TOKEN')]) {
        String codigo = sh(returnStdout: true, label: "GitHub status ${a.context}: ${a.state}", script: """
            curl -sS -o /dev/null -w '%{http_code}' -X POST \
              -H "Authorization: Bearer \$GH_TOKEN" -H 'Accept: application/vnd.github+json' \
              --data @.github-status.json https://api.github.com/repos/${ctx.repo}/statuses/${ctx.sha} || true
        """).trim()
        if (codigo != '201') {
            echo "Aviso: GitHub respondió ${codigo} al publicar ${a.context} (¿el token tiene 'Commit statuses: write'?)"
        }
    }
}

// Al empezar: "pending" en lo que se va a validar, "success" explicativo en lo que se omite
void inicio(Map ctx) {
    call(ctx: ctx, context: 'fcore/pipeline', state: 'pending', description: "En ejecución · ${ctx.motivo}")
    for (String m in ['backend', 'frontend']) {
        if (ctx[m]) {
            call(ctx: ctx, context: "fcore/${m}", state: 'pending', description: ctx.plan[m].join(' → '))
        } else {
            call(ctx: ctx, context: "fcore/${m}", state: 'success', description: 'Sin cambios en el módulo: omitido')
        }
    }
    if (ctx.sonar) call(ctx: ctx, context: 'fcore/sonarqube', state: 'pending', description: 'Análisis pendiente')
}

// Al terminar (post always): estado final de cada módulo y del pipeline
void resultados(Map ctx) {
    if (!ctx?.sha) return
    for (String m in ['backend', 'frontend']) {
        if (ctx[m]) {
            List estado = estadoModulo(ctx, m)
            call(ctx: ctx, context: "fcore/${m}", state: estado[0], description: estado[1])
        }
    }
    if (ctx.sonar) {
        String gate = ctx.sonarGate
        call(ctx: ctx, context: 'fcore/sonarqube',
             state: gate == 'OK' ? 'success' : gate ? 'failure' : 'error',
             description: gate ? "Quality gate: ${gate}" : 'El análisis no llegó a completarse')
    }
    String r = currentBuild.currentResult
    call(ctx: ctx, context: 'fcore/pipeline',
         state: r == 'SUCCESS' ? 'success' : r == 'ABORTED' ? 'error' : 'failure',
         description: "${r} en ${currentBuild.durationString.replace(' and counting', '')}")
}

private List estadoModulo(Map ctx, String m) {
    if (m in ctx.fallidos) return ['failure', 'Falló: revisa el log del build']
    List faltan = []
    for (String paso in ctx.plan[m]) {
        if (!ctx.hechos.contains("${m}:${paso}".toString())) faltan << paso
    }
    if (faltan) return ['error', "No se completó: ${faltan.join(', ')} (se detuvo por otra etapa)"]
    if (m in ctx.inestables) return ['failure', 'Quality gate: el cambio agrega issues nuevos']
    return ['success', "OK: ${ctx.plan[m].join(' → ')}"]
}
