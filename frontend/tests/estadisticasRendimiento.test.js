import test from 'node:test';
import assert from 'node:assert/strict';
import { resumirTiempos } from '../e2e/helpers/datos-estadisticas.mjs';

test('calcula media y percentiles por rango próximo sin modificar las muestras', () => {
  const muestras = Array.from({ length: 30 }, (_, i) => 30 - i);
  assert.deepEqual(resumirTiempos(muestras), { muestras: 30, mediaMs: 15.5, p50Ms: 15, p95Ms: 29, maxMs: 30 });
  assert.equal(muestras[0], 30);
});
test('admite una sola muestra y tiempos de cero milisegundos', () => {
  assert.deepEqual(resumirTiempos([0]), { muestras: 1, mediaMs: 0, p50Ms: 0, p95Ms: 0, maxMs: 0 });
});
test('rechaza mediciones vacías o inválidas en lugar de producir percentiles engañosos', () => {
  for (const muestras of [null, [], [NaN], [Infinity], [-1], ['2']]) assert.throws(() => resumirTiempos(muestras));
});
