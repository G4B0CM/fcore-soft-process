// Quality gate de ESLint: falla si hay issues en las líneas que cambió la rama respecto
// de su rama base. Equivale a diff-quality, que no soporta TypeScript.
// Uso: node eslint-nuevos.js <eslint.json> <ref-base>
const { execSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const [reporte, base] = process.argv.slice(2);
const raiz = execSync('git rev-parse --show-toplevel').toString().trim();

// Líneas agregadas o modificadas por archivo, a partir del diff sin contexto
const diff = execSync(`git diff -U0 ${base}...HEAD -- fe-fcore`, { maxBuffer: 64 * 1024 * 1024 }).toString();
const cambiadas = {};
let archivo = null;
for (const linea of diff.split('\n')) {
  if (linea.startsWith('+++ ')) {
    archivo = linea === '+++ /dev/null' ? null : linea.slice(6);
    if (archivo) cambiadas[archivo] = cambiadas[archivo] || new Set();
  } else if (archivo && linea.startsWith('@@')) {
    const m = /\+(\d+)(?:,(\d+))?/.exec(linea);
    const inicio = Number(m[1]);
    const cantidad = m[2] === undefined ? 1 : Number(m[2]);
    for (let i = 0; i < cantidad; i++) cambiadas[archivo].add(inicio + i);
  }
}

const resultados = JSON.parse(fs.readFileSync(reporte, 'utf8'));
let total = 0;
const nuevos = [];
for (const r of resultados) {
  const relativo = path.relative(raiz, r.filePath).split(path.sep).join('/');
  for (const m of r.messages) {
    total++;
    if (cambiadas[relativo] && cambiadas[relativo].has(m.line)) {
      nuevos.push(`${relativo}:${m.line}:${m.column} ${m.ruleId || 'parse-error'} ${m.message}`);
    }
  }
}

const lineas = Object.values(cambiadas).reduce((n, s) => n + s.size, 0);
console.log(`ESLint: ${total} issues en total · ${lineas} líneas cambiadas respecto de ${base} · ${nuevos.length} issues nuevos`);
if (nuevos.length) {
  console.log('Issues en líneas cambiadas:\n  ' + nuevos.join('\n  '));
  process.exit(1);
}
