import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { dirname, join, resolve } from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import { extractFunName, parseKotlinFile } from './find-code.mjs';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const script = join(root, 'scripts', 'find-code.mjs');

function runCli(args) {
  return spawnSync(process.execPath, [script, ...args], {
    cwd: root,
    encoding: 'utf8',
  });
}

test('extractFunName handles receivers, generics, and simple functions', () => {
  assert.equal(extractFunName('foo(a: Int)'), 'foo');
  assert.equal(extractFunName('Modifier.blockInput(): Modifier'), 'blockInput');
  assert.equal(extractFunName('<T : Any> List<T>.safeGet(i: Int): T?'), 'safeGet');
  assert.equal(extractFunName('androidx.compose.foundation.lazy.LazyListScope.Header()'), 'Header');
  assert.equal(extractFunName('`my weird fun`()'), 'my weird fun');
});

test('parseKotlinFile tracks multi-line Compose signatures, default lambdas, and nested comments', () => {
  const sample = [
    'package demo.ui',
    '',
    '/** 歌单头部组件。 */',
    '@OptIn(ExperimentalMaterial3Api::class)',
    '@Composable',
    'fun DemoHeader(',
    '    title: String,',
    '    onClick: () -> Unit = {},',
    '    onExtra: () -> Unit = { val x = """{ ignored }""" },',
    ') {',
    '    /* nested /* block { comment } */ still ignored */',
    '    val text = "brace } inside string"',
    '    if (title.isNotEmpty()) {',
    '        println(text)',
    '    }',
    '}',
    '',
    'class DemoModel {',
    '    fun refresh() {',
    '        println("ok")',
    '    }',
    '}',
  ].join('\n');

  const parsed = parseKotlinFile('app/src/commonMain/kotlin/demo/ui/Demo.kt', sample);
  assert.equal(parsed.symbols.length, 3);

  const header = parsed.symbols[0];
  assert.equal(header.kind, 'Composable');
  assert.equal(header.name, 'DemoHeader');
  assert.equal(header.startLine, 6);
  assert.equal(header.endLine, 16);
  assert.equal(header.doc, '歌单头部组件。');

  const model = parsed.symbols[1];
  assert.equal(model.kind, 'class');
  assert.equal(model.name, 'DemoModel');
  assert.equal(model.startLine, 18);
  assert.equal(model.endLine, 22);

  const refresh = parsed.symbols[2];
  assert.equal(refresh.kind, 'fun');
  assert.equal(refresh.name, 'refresh');
  assert.equal(refresh.depth, 1);
  assert.equal(refresh.startLine, 19);
  assert.equal(refresh.endLine, 21);
});

test('CLI resolves routes, qualified Chinese i18n usages, outlines, and refs on repo', () => {
  const search = runCli(['歌词投放', '--json']);
  assert.equal(search.status, 0, search.stderr);
  const data = JSON.parse(search.stdout);
  assert.ok(data.routes.some((r) => r.route === 'LyricPushSettings'));
  assert.ok(data.i18n.some((e) => e.qualified === 'lyricPush.screenTitle'));
  assert.ok(data.i18nUsages.some((u) => u.file.endsWith('LyricPushSettingsScreen.kt')));
  assert.ok(data.i18nUsages.every((u) => !u.file.endsWith('AudioEffectSettingsScreen.kt')));

  const outline = runCli(['--outline', 'PlaylistDetailScreen', '--json']);
  assert.equal(outline.status, 0, outline.stderr);
  const outlineData = JSON.parse(outline.stdout);
  const narrow = outlineData.symbols.find((s) => s.name === 'NarrowLayout');
  assert.ok(narrow && narrow.endLine - narrow.startLine > 100, 'NarrowLayout should span >100 lines');

  const refs = runCli(['--refs', 'setWasapiExclusive', '--json']);
  assert.equal(refs.status, 0, refs.stderr);
  const refsData = JSON.parse(refs.stdout);
  assert.ok(refsData.total >= 3);
});
