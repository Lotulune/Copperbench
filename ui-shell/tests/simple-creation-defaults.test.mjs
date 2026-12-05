import test from 'node:test';
import assert from 'node:assert/strict';
import { creationIdeas, creationModId } from '../src/onboarding/simpleCreationDefaults.ts';

test('starter ideas only suggest what the workspace kind can make', () => {
  const english = kind => creationIdeas(kind).map(([, en]) => en).join(' ');
  assert.match(english('mod'), /ore/);
  assert.match(english(undefined), /ore/, 'unknown kinds keep the mod ideas');
  for (const kind of ['data_pack', 'resource_pack']) {
    assert.equal(creationIdeas(kind).length, 2);
    assert.doesNotMatch(english(kind), /glowing ore|sword with a special effect/, kind);
  }
  assert.match(english('data_pack'), /recipe/);
  assert.match(english('resource_pack'), /texture/);
});

test('display names become valid bounded namespaces without losing a non-Latin name', () => {
  assert.equal(creationModId('Copper Lantern', 'work_123'), 'copper_lantern');
  assert.equal(creationModId('林间铜灯', 'work_123'), 'work_123');
  assert.equal(creationModId('123', 'work_123'), 'work_123');
  assert.match(creationModId('9 lights', 'work_123'), /^[a-z][a-z0-9_]{1,31}$/);
  assert.equal(creationModId('x'.repeat(80), 'work_123').length, 32);
});
