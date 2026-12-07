// Envuelve un paso de un módulo (backend/frontend) y registra cómo terminó, para que
// la notificación a GitHub informe el estado real de cada módulo.
//   fcoreModulo(ctx, 'backend', 'pytest') { ... }
// Los quality gates los atribuye cada paso de lint con issuesNuevos(), no este wrapper:
// con etapas en paralelo, el resultado global del build no dice qué módulo lo cambió.
// (Las ramas paralelas de un pipeline corren en un solo hilo CPS: no hace falta sincronizar.)
def call(Map ctx, String modulo, String paso, Closure cuerpo) {
    try {
        cuerpo()
    } catch (e) {
        if (!(modulo in ctx.fallidos)) ctx.fallidos << modulo
        throw e
    }
    ctx.hechos << "${modulo}:${paso}".toString()
}
