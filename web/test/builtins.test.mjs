import assert from 'node:assert/strict';
import test from 'node:test';
import { builtinCommands, catalog } from '../builtins.js';

test('only selected built-ins own commands, and shop requires economy', () => {
  const all = builtinCommands(catalog.map(p=>p.id));
  assert.equal(new Set(all).size,all.length);
  assert.deepEqual(builtinCommands(['crossplay']),[]);
  assert.deepEqual(builtinCommands(['permissions']),['role']);
  assert.throws(()=>builtinCommands(['shop']),/AcloudEconomy/);
  assert.ok(builtinCommands(['economy','shop']).includes('buy'));
});

test('command collisions respect active third-party plugin permissions', () => {
  const module = {enabled:true, grants:['commands'], commands:['home']};
  assert.throws(()=>builtinCommands(['essentials'],[module]),/home/);
  for (const change of [{enabled:false},{grants:[]}]) {
    assert.ok(builtinCommands(['essentials'],[{...module,...change}]).includes('home'));
  }
});
