#!/usr/bin/env node
/**
 * find-code.mjs — CPPlayer-KMP 零维护轻量代码索引与定位 CLI。
 *
 * 按需扫描生产源码（默认跳过 build/、native/、reference/、artifacts/、测试与 *.generated.kt），
 * 为 AI 与开发者提供 1 跳精准定位，避免全仓盲搜或整读 1000+ 行巨型文件。
 *
 * 用法：
 *   node scripts/find-code.mjs <关键词...>            # 综合查路由、中文 i18n→UI 调用点、符号与 KDoc
 *   node scripts/find-code.mjs --route [关键词]       # 查 AppRoute -> Screen 文件与行号
 *   node scripts/find-code.mjs --outline <文件名片段> # 查看超大文件的类 / Composable / 方法起止行号
 *   node scripts/find-code.mjs --refs <标识符>        # 按架构分层列出调用点（core / app / platform / sdk）
 *   node scripts/find-code.mjs --map                  # 输出动态仓库导航概览
 *
 * 可选参数：
 *   --layer <app|core|sdk|android|desktop|ui|i18n>    # 限制范围
 *   --tests                                           # 包含测试文件
 *   --generated                                       # 包含 *.generated.kt
 *   --limit <N>                                       # 每类最多返回条数（默认 12）
 *   --json                                            # JSON 输出
 */

import { execFileSync } from 'node:child_process';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { basename, dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const DEFAULT_ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');

const SKIP_DIRS = new Set([
  '.git', '.gradle', '.kotlin', '.cxx', '.idea', '.jbr', '.openj9',
  '.release-cache', '.workbuddy', '.workbuddy-ai',
  'build', 'artifacts', 'native', 'reference', 'node_modules', 'target', 'dist-jbr',
]);

const MODIFIERS_RE = /^(?:(?:public|internal|private|protected|sealed|data|value|inline|noinline|crossinline|infix|operator|tailrec|external|override|open|abstract|final|suspend|actual|expect|annotation|inner)\s+)*/;

/**
 * 列出仓库内文件（优先 git，含未跟踪但不被 ignore 的文件；非 git 目录回退到目录遍历）。
 */
export function listRepoFiles(root) {
  try {
    const out = execFileSync(
      'git',
      ['ls-files', '--cached', '--others', '--exclude-standard'],
      { cwd: root, encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 }
    );
    return out.split(/\r?\n/).filter(Boolean);
  } catch {
    const out = [];
    const walk = (dir) => {
      for (const entry of readdirSync(dir, { withFileTypes: true })) {
        if (entry.isDirectory()) {
          if (SKIP_DIRS.has(entry.name) || entry.name.startsWith('build-') || entry.name.startsWith('.gradle-')) {
            continue;
          }
          walk(join(dir, entry.name));
        } else {
          out.push(relative(root, join(dir, entry.name)).split('\\').join('/'));
        }
      }
    };
    walk(root);
    return out;
  }
}

export function isTestFile(rel) {
  return (
    rel.includes('/commonTest/') ||
    rel.includes('/desktopTest/') ||
    rel.includes('/androidTest/') ||
    rel.includes('/jvmTest/') ||
    rel.includes('/wasmJsTest/') ||
    rel.includes('/tests/') ||
    rel.endsWith('Test.kt')
  );
}

export function isExampleFile(rel) {
  return rel.includes('/examples/');
}

export function classifyLayer(rel) {
  if (rel.startsWith('provider-sdk-kmp/')) return 'sdk';
  if (rel.startsWith('app-android/')) return 'android';
  if (rel.includes('/i18n/')) return 'i18n';
  if (rel.includes('/ui/')) return 'ui';
  if (rel.includes('/presentation/') || rel.includes('/repository/') || rel.endsWith('/AppModel.kt')) return 'app-state';
  if (rel.startsWith('core/src/desktopMain/')) return 'core-desktop';
  if (rel.startsWith('core/src/androidMain/')) return 'core-android';
  if (rel.startsWith('core/')) return 'core';
  if (rel.startsWith('app/src/desktopMain/')) return 'app-desktop';
  if (rel.startsWith('app/src/androidMain/')) return 'app-android';
  if (rel.startsWith('app/')) return 'app';
  return 'other';
}

function matchesLayer(rel, layer) {
  if (!layer) return true;
  const l = layer.toLowerCase();
  if (l === 'app') return rel.startsWith('app/') || rel.startsWith('app-android/');
  if (l === 'core') return rel.startsWith('core/');
  if (l === 'sdk') return rel.startsWith('provider-sdk-kmp/');
  if (l === 'android') return rel.includes('/androidMain/') || rel.startsWith('app-android/');
  if (l === 'desktop') return rel.includes('/desktopMain/');
  if (l === 'ui') return rel.includes('/ui/');
  if (l === 'i18n') return rel.includes('/i18n/');
  return rel.toLowerCase().includes(l);
}

/**
 * 从 `fun ...` 声明头部提取函数名（跳过泛型 `<T>` 与扩展接收者 `Receiver.`）。
 */
export function extractFunName(afterFunKeyword) {
  let i = 0;
  const s = afterFunKeyword.trimStart();
  // Skip leading generic parameters: fun <T : Foo> ...
  if (s[i] === '<') {
    let angle = 0;
    while (i < s.length) {
      if (s[i] === '<') angle++;
      else if (s[i] === '>') {
        angle--;
        if (angle === 0) {
          i++;
          break;
        }
      }
      i++;
    }
  }
  const rest = s.slice(i).trimStart();
  const parenIdx = rest.indexOf('(');
  if (parenIdx <= 0) {
    const simple = rest.match(/^([A-Za-z_][A-Za-z0-9_]*)/);
    return simple ? simple[1] : null;
  }
  let head = rest.slice(0, parenIdx).trim();
  // Strip optional trailing type arguments on function name? Not valid in Kotlin before (,
  // Wait: in Kotlin generic function name is before (, e.g. fun foo<T>(...), already stripped? No, generic is before name.
  // Strip receiver ending with `.` outside angle brackets/parens
  let angle = 0;
  let paren = 0;
  let lastTopDot = -1;
  for (let k = 0; k < head.length; k++) {
    const ch = head[k];
    if (ch === '<') angle++;
    else if (ch === '>') angle = Math.max(0, angle - 1);
    else if (ch === '(') paren++;
    else if (ch === ')') paren = Math.max(0, paren - 1);
    else if (ch === '.' && angle === 0 && paren === 0) lastTopDot = k;
  }
  const fnPart = (lastTopDot >= 0 ? head.slice(lastTopDot + 1) : head).trim();
  const m = fnPart.match(/^(`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)$/);
  return m ? m[1].replace(/^`|`$/g, '') : null;
}

/**
 * 单遍扫描 Kotlin 文件：提取 KDoc、符号定义、精确起止行号。
 */
export function parseKotlinFile(rel, text) {
  const lines = text.split(/\r?\n/);
  const pkgMatch = text.match(/^\s*package\s+([\w.]+)/m);
  const pkg = pkgMatch ? pkgMatch[1] : '';

  const symbols = [];
  const stack = []; // { symbol, targetDepth }
  let pendingDecl = null; // { symbol, sigParenDepth, hasParens, seenBodyEq }

  let braceDepth = 0;
  let blockCommentDepth = 0;
  let inTripleString = false;
  let inKdoc = false;
  let kdocLines = [];
  let pendingDoc = '';
  let hasComposable = false;

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const trimmed = line.trim();
    const lineNum = i + 1;

    // 1. KDoc tracking (only when not already inside triple string or deeper block comment)
    if (!inTripleString && blockCommentDepth === 0 && trimmed.startsWith('/**')) {
      inKdoc = true;
      kdocLines = [];
      const inner = trimmed.replace(/^\/\*\*\s?/, '').replace(/\*\/\s*$/, '').trim();
      if (inner && !inner.startsWith('@')) kdocLines.push(inner);
      if (trimmed.endsWith('*/') && trimmed.length > 4) {
        inKdoc = false;
        pendingDoc = kdocLines[0] || '';
      }
    } else if (inKdoc) {
      if (trimmed.includes('*/')) {
        inKdoc = false;
        const inner = trimmed.replace(/\*\/.*$/, '').replace(/^\*\s?/, '').trim();
        if (inner && !inner.startsWith('@')) kdocLines.push(inner);
        pendingDoc = kdocLines.find((l) => l && !l.startsWith('⚠️')) || kdocLines[0] || '';
      } else {
        const inner = trimmed.replace(/^\*\s?/, '').trim();
        if (inner && !inner.startsWith('@')) kdocLines.push(inner);
      }
    }

    // 2. Track annotations preceding declaration (only outside comments/strings)
    if (!inKdoc && blockCommentDepth === 0 && !inTripleString) {
      if (/^@Composable\b/.test(trimmed)) {
        hasComposable = true;
      }
    }

    // 3. Match top-level or depth-1 declarations (ignore inside function bodies)
    let matchedDecl = null;
    if (!inKdoc && blockCommentDepth === 0 && !inTripleString && braceDepth <= 1) {
      const strippedMod = line.trimStart().replace(MODIFIERS_RE, '');
      let kind = null;
      let name = null;

      if (/^enum\s+class\s+([A-Za-z_][A-Za-z0-9_]*)/.test(strippedMod)) {
        kind = 'enum';
        name = strippedMod.match(/^enum\s+class\s+([A-Za-z_][A-Za-z0-9_]*)/)[1];
      } else if (/^(?:class|interface|object)\s+([A-Za-z_][A-Za-z0-9_]*)/.test(strippedMod)) {
        const m = strippedMod.match(/^(class|interface|object)\s+([A-Za-z_][A-Za-z0-9_]*)/);
        kind = m[1];
        name = m[2];
      } else if (/^companion\s+object\b/.test(strippedMod)) {
        const m = strippedMod.match(/^companion\s+object(?:\s+([A-Za-z_][A-Za-z0-9_]*))?/);
        kind = 'object';
        name = m?.[1] || 'Companion';
      } else if (/^fun\s+/.test(strippedMod)) {
        const fnName = extractFunName(strippedMod.slice(4));
        if (fnName) {
          kind = hasComposable ? 'Composable' : 'fun';
          name = fnName;
        }
      }

      if (kind && name) {
        matchedDecl = {
          file: rel,
          layer: classifyLayer(rel),
          kind,
          name,
          startLine: lineNum,
          endLine: lineNum,
          depth: braceDepth,
          doc: pendingDoc.slice(0, 90),
        };
        symbols.push(matchedDecl);
        pendingDecl = { symbol: matchedDecl, sigParenDepth: 0, hasParens: false, seenBodyEq: false };
        pendingDoc = '';
        hasComposable = false;
      } else if (trimmed && !trimmed.startsWith('@') && !trimmed.startsWith('//') && !trimmed.startsWith('/*')) {
        pendingDoc = '';
        hasComposable = false;
      }
    }

    // 4. Accurate brace & comment/string scan for this line
    let j = 0;
    let inString = false;
    let inChar = false;

    while (j < line.length) {
      const ch = line[j];
      const next = line[j + 1];

      if (inTripleString) {
        if (ch === '"' && line[j + 1] === '"' && line[j + 2] === '"') {
          inTripleString = false;
          j += 3;
          continue;
        }
        j++;
        continue;
      }

      if (blockCommentDepth > 0) {
        if (ch === '/' && next === '*') {
          blockCommentDepth++;
          j += 2;
          continue;
        }
        if (ch === '*' && next === '/') {
          blockCommentDepth--;
          j += 2;
          continue;
        }
        j++;
        continue;
      }

      if (inString) {
        if (ch === '\\') {
          j += 2;
          continue;
        }
        if (ch === '"') inString = false;
        j++;
        continue;
      }

      if (inChar) {
        if (ch === '\\') {
          j += 2;
          continue;
        }
        if (ch === "'") inChar = false;
        j++;
        continue;
      }

      // Normal code
      if (ch === '/' && next === '/') break; // line comment
      if (ch === '/' && next === '*') {
        blockCommentDepth++;
        j += 2;
        continue;
      }
      if (ch === '"' && line[j + 1] === '"' && line[j + 2] === '"') {
        inTripleString = true;
        j += 3;
        continue;
      }
      if (ch === '"') {
        inString = true;
        j++;
        continue;
      }
      if (ch === "'") {
        inChar = true;
        j++;
        continue;
      }

      if (pendingDecl && braceDepth === pendingDecl.symbol.depth) {
        if (ch === '(') {
          pendingDecl.hasParens = true;
          pendingDecl.sigParenDepth++;
        } else if (ch === ')') {
          pendingDecl.sigParenDepth = Math.max(0, pendingDecl.sigParenDepth - 1);
        } else if (ch === '=' && pendingDecl.sigParenDepth === 0) {
          pendingDecl.seenBodyEq = true;
        }
      }

      if (ch === '{') {
        if (pendingDecl && braceDepth === pendingDecl.symbol.depth && pendingDecl.sigParenDepth === 0) {
          stack.push({ symbol: pendingDecl.symbol, targetDepth: braceDepth });
          pendingDecl = null;
        }
        braceDepth++;
      } else if (ch === '}') {
        braceDepth = Math.max(0, braceDepth - 1);
        while (stack.length > 0 && braceDepth <= stack[stack.length - 1].targetDepth) {
          const top = stack.pop();
          top.symbol.endLine = lineNum;
        }
        if (pendingDecl && braceDepth < pendingDecl.symbol.depth) {
          pendingDecl = null;
        }
      }
      j++;
    }

    // Clear expression-body or header-only declarations (like interface methods without body)
    if (pendingDecl && !matchedDecl && pendingDecl.sigParenDepth === 0) {
      if (pendingDecl.seenBodyEq) {
        pendingDecl.symbol.endLine = lineNum;
        pendingDecl = null;
      } else if (trimmed && !trimmed.startsWith(':') && !trimmed.startsWith('where ') && !trimmed.startsWith(')') && !trimmed.startsWith('->')) {
        // Likely an abstract/interface signature with no `{` body
        if (braceDepth === pendingDecl.symbol.depth && pendingDecl.hasParens && lineNum > pendingDecl.symbol.startLine) {
          pendingDecl = null;
        }
      }
    }
  }

  // Close any unclosed symbols at EOF
  while (stack.length > 0) {
    stack.pop().symbol.endLine = lines.length;
  }

  return { file: rel, pkg, lines: lines.length, layer: classifyLayer(rel), symbols };
}

/**
 * 提取所有 i18n 字符串（同时支持 CpStringsZh.kt 和 LyricPushStrings.kt 等拆分文件中的中文文案），
 * 并解析所属 CpStrings 分组属性（如 `lyricPush.screenTitle`），避免同名通用字段跨页误命中。
 */
export function extractI18nEntries(root, i18nFiles) {
  const ifaceToGroup = new Map();
  const cpStringsRel = i18nFiles.find((f) => f.endsWith('/CpStrings.kt'));
  if (cpStringsRel && existsSync(join(root, cpStringsRel))) {
    const cpText = readFileSync(join(root, cpStringsRel), 'utf8');
    const cpBlock = cpText.match(/interface\s+CpStrings\s*\{([\s\S]*?)\n\}/);
    if (cpBlock) {
      for (const m of cpBlock[1].matchAll(/val\s+([A-Za-z_]\w*)\s*:\s*([A-Za-z_]\w*)/g)) {
        ifaceToGroup.set(m[2], m[1]);
      }
    }
  }

  const entries = [];
  for (const rel of i18nFiles) {
    const full = join(root, rel);
    if (!existsSync(full)) continue;
    const text = readFileSync(full, 'utf8');
    const lines = text.split(/\r?\n/);
    const isEnFile = rel.endsWith('En.kt');

    let currentIface = null;
    let currentGroup = null;
    let groupDepth = -1;
    let depth = 0;

    for (let i = 0; i < lines.length; i++) {
      const line = lines[i];

      const groupMatch = line.match(/(?:object\s+\w*\s*:\s*|override\s+val\s+(\w+)\s*(?::\s*(\w+))?\s*=\s*object\s*:\s*)([A-Za-z_]\w*)/);
      if (groupMatch) {
        currentIface = groupMatch[3];
        currentGroup = groupMatch[1] || ifaceToGroup.get(currentIface) || null;
        groupDepth = depth;
      }

      // Match `override val prop = "..."` or `override fun prop(...) = "..."`
      const m = line.match(/^\s*override\s+(?:val|fun)\s+([A-Za-z_][A-Za-z0-9_]*)(?:\([^)]*\))?(?:\s*:\s*String)?\s*=\s*(.*)$/);
      if (m) {
        const prop = m[1];
        let rhs = m[2].trim();
        let look = i + 1;
        while ((rhs.endsWith('+') || !rhs) && look < lines.length && look <= i + 3) {
          rhs += ' ' + lines[look].trim();
          look++;
        }
        const strParts = [...rhs.matchAll(/"((?:\\.|[^"\\])*)"/g)].map((x) => x[1]);
        if (strParts.length > 0) {
          const value = strParts.join('');
          if (value.length >= 2) {
            entries.push({
              prop,
              group: currentGroup,
              qualified: currentGroup ? `${currentGroup}.${prop}` : prop,
              value,
              lang: isEnFile ? 'en' : (/[\u4e00-\u9fff]/.test(value) ? 'zh' : 'other'),
              file: rel,
              line: i + 1,
            });
          }
        }
      }

      const stripped = line.replace(/"(?:\\.|[^"\\])*"/g, '').replace(/\/\/.*$/, '');
      for (const ch of stripped) {
        if (ch === '{') depth++;
        else if (ch === '}') {
          depth = Math.max(0, depth - 1);
          if (groupDepth >= 0 && depth <= groupDepth) {
            currentIface = null;
            currentGroup = null;
            groupDepth = -1;
          }
        }
      }
    }
  }
  return entries;
}

/**
 * 解析 AppRoute.kt + AppNavigation.kt 的路由映射。
 */
export function extractRoutes(root, fileMap) {
  const routeFile = 'app/src/commonMain/kotlin/cp/player/app/presentation/navigation/AppRoute.kt';
  const navFile = 'app/src/commonMain/kotlin/cp/player/app/ui/navigation/AppNavigation.kt';
  const routeFull = join(root, routeFile);
  const navFull = join(root, navFile);
  if (!existsSync(routeFull) || !existsSync(navFull)) return [];

  const routeLines = readFileSync(routeFull, 'utf8').split(/\r?\n/);
  const navText = readFileSync(navFull, 'utf8');

  const routes = [];
  let doc = '';
  for (let i = 0; i < routeLines.length; i++) {
    const line = routeLines[i].trim();
    const docMatch = line.match(/^\/\*\*\s*(.+?)\s*\*\/$/);
    if (docMatch) {
      doc = docMatch[1];
      continue;
    }
    const decl = line.match(/^(?:data\s+)?(?:class|object)\s+([A-Za-z_][A-Za-z0-9_]*)/);
    if (decl) {
      const routeName = decl[1];
      // Find mapping in AppNavigation.kt
      const navMatch = navText.match(
        new RegExp(`(?:is\\s+)?AppRoute\\.${routeName}\\b[^\\n]*->\\s*(?:[\\w.]+\\.)?([A-Z][A-Za-z0-9_]*Screen)\\b`)
      );
      const screenName = navMatch ? navMatch[1] : null;
      let screenTarget = null;
      if (screenName) {
        for (const info of fileMap.values()) {
          const hit = info.symbols.find((s) => s.name === screenName);
          if (hit) {
            screenTarget = `${hit.file}:L${hit.startLine}-L${hit.endLine}`;
            break;
          }
        }
      }
      routes.push({
        route: routeName,
        routeLine: i + 1,
        doc,
        screen: screenName,
        target: screenTarget,
      });
      doc = '';
    } else if (line && !line.startsWith('*') && !line.startsWith('/')) {
      if (!line.startsWith('val ') && !line.startsWith(')')) doc = '';
    }
  }
  return routes;
}

export function buildIndex(root, opts = {}) {
  const t0 = performance.now();
  const allFiles = listRepoFiles(root);
  const ktFiles = allFiles.filter((f) => {
    if (!f.endsWith('.kt')) return false;
    if (!opts.generated && f.endsWith('.generated.kt')) return false;
    if (!opts.tests && isTestFile(f)) return false;
    if (isExampleFile(f)) return false;
    if (!matchesLayer(f, opts.layer)) return false;
    return existsSync(join(root, f));
  });

  const parsedFiles = new Map();
  const allSymbols = [];
  const i18nFiles = [];

  for (const rel of ktFiles) {
    if (rel.includes('/i18n/')) i18nFiles.push(rel);
    const text = readFileSync(join(root, rel), 'utf8');
    // Skip parsing thousands of string constants as functions in CpStrings* files
    if (rel.includes('/i18n/') && (rel.endsWith('CpStrings.kt') || rel.endsWith('CpStringsZh.kt') || rel.endsWith('CpStringsEn.kt'))) {
      parsedFiles.set(rel, {
        file: rel,
        pkg: 'cp.player.app.i18n',
        lines: text.split(/\r?\n/).length,
        layer: 'i18n',
        symbols: [],
      });
      continue;
    }
    const parsed = parseKotlinFile(rel, text);
    parsedFiles.set(rel, parsed);
    allSymbols.push(...parsed.symbols);
  }

  const i18n = extractI18nEntries(root, i18nFiles);
  const routes = extractRoutes(root, parsedFiles);
  const elapsedMs = Math.round(performance.now() - t0);

  return { parsedFiles, allSymbols, i18n, routes, elapsedMs, totalFiles: ktFiles.length };
}

function findI18nUsages(root, i18nHits, opts = {}) {
  if (i18nHits.length === 0) return [];
  const qualifiedPatterns = [];
  const bareProps = [];
  for (const hit of i18nHits.slice(0, 10)) {
    if (hit.group) qualifiedPatterns.push(`${hit.group}\\.${hit.prop}`);
    else bareProps.push(hit.prop);
  }
  const parts = [...new Set([...qualifiedPatterns, ...bareProps])];
  if (parts.length === 0) return [];
  const pattern = `\\.(${parts.join('|')})([^A-Za-z0-9_]|$)`;
  const searchPaths = opts.tests
    ? ['app/src', 'core/src']
    : ['app/src/commonMain/kotlin', 'app/src/desktopMain/kotlin', 'app/src/androidMain/kotlin', 'core/src/commonMain/kotlin'];
  const existingPaths = searchPaths.filter((p) => existsSync(join(root, p)));
  if (existingPaths.length === 0) return [];

  try {
    const out = execFileSync(
      'git',
      ['grep', '-n', '-E', pattern, '--', ...existingPaths, ':!**/i18n/**'],
      { cwd: root, encoding: 'utf8', maxBuffer: 4 * 1024 * 1024 }
    );
    return out.split(/\r?\n/).filter(Boolean).map((line) => {
      const m = line.match(/^([^:]+):(\d+):(.*)$/);
      return m ? { file: m[1], line: Number(m[2]), preview: m[3].trim() } : null;
    }).filter(Boolean);
  } catch {
    return [];
  }
}

function scoreSymbol(sym, terms) {
  const nameL = sym.name.toLowerCase();
  const docL = (sym.doc || '').toLowerCase();
  const fileL = sym.file.toLowerCase();
  let score = 0;

  for (const t of terms) {
    const q = t.toLowerCase();
    let termScore = 0;
    if (nameL === q) termScore += 120;
    else if (nameL.includes(q)) termScore += 65;
    if (basename(fileL).includes(q)) termScore += 45;
    if (docL.includes(q)) termScore += 50;
    if (fileL.includes(q)) termScore += 20;
    if (termScore === 0) return 0; // AND semantics across multiple query words
    score += termScore;
  }

  if (sym.kind === 'Composable') score += 12;
  if (sym.kind === 'class' || sym.kind === 'interface' || sym.kind === 'object') score += 8;
  if (sym.depth === 0) score += 6;
  return score;
}

function runRefs(root, identifier, opts = {}) {
  const paths = opts.tests
    ? ['app/src', 'core/src', 'provider-sdk-kmp/src', 'app-android/src']
    : [
        'app/src/commonMain/kotlin', 'app/src/desktopMain/kotlin', 'app/src/androidMain/kotlin', 'app/src/jvmMain/kotlin',
        'core/src/commonMain/kotlin', 'core/src/desktopMain/kotlin', 'core/src/androidMain/kotlin', 'core/src/jvmMain/kotlin',
        'provider-sdk-kmp/src/commonMain/kotlin', 'provider-sdk-kmp/src/jvmMain/kotlin',
      ];
  const validPaths = paths.filter((p) => existsSync(join(root, p)));
  if (validPaths.length === 0) return [];

  try {
    const out = execFileSync(
      'git',
      ['grep', '-n', '-w', '-F', identifier, '--', ...validPaths],
      { cwd: root, encoding: 'utf8', maxBuffer: 4 * 1024 * 1024 }
    );
    return out.split(/\r?\n/).filter(Boolean).map((line) => {
      const m = line.match(/^([^:]+):(\d+):(.*)$/);
      return m ? { file: m[1], line: Number(m[2]), layer: classifyLayer(m[1]), preview: m[3].trim() } : null;
    }).filter(Boolean);
  } catch {
    return [];
  }
}

function printHelp() {
  console.log(`CPPlayer-KMP 代码定位工具 (scripts/find-code.mjs)

用法:
  node scripts/find-code.mjs <关键词...>            # 查路由 + 中文UI文案调用点 + 符号/KDoc
  node scripts/find-code.mjs --route [关键词]       # 查 AppRoute -> Screen 映射
  node scripts/find-code.mjs --outline <文件名>     # 查看大文件内部结构与 Lstart-Lend 行号
  node scripts/find-code.mjs --refs <标识符>        # 按分层列出引用点
  node scripts/find-code.mjs --map                  # 输出模块与巨型文件概览

参数:
  --layer <app|core|sdk|android|desktop|ui|i18n>  过滤模块/分层
  --tests                                         包含测试文件
  --generated                                     包含 *.generated.kt
  --limit <N>                                     每类最多条数 (默认 12)
  --json                                          JSON 输出`);
}

function parseArgs(argv) {
  const opts = {
    mode: 'search',
    terms: [],
    layer: null,
    tests: false,
    generated: false,
    limit: 12,
    json: false,
  };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '-h' || a === '--help') opts.mode = 'help';
    else if (a === '--route') opts.mode = 'route';
    else if (a === '--outline') opts.mode = 'outline';
    else if (a === '--refs') opts.mode = 'refs';
    else if (a === '--map') opts.mode = 'map';
    else if (a === '--tests') opts.tests = true;
    else if (a === '--generated') opts.generated = true;
    else if (a === '--json') opts.json = true;
    else if (a === '--layer' && argv[i + 1]) opts.layer = argv[++i];
    else if (a === '--limit' && argv[i + 1]) opts.limit = Math.max(1, Number(argv[++i]) || 12);
    else opts.terms.push(a);
  }
  return opts;
}

function main() {
  const opts = parseArgs(process.argv.slice(2));
  if (opts.mode === 'help' || (opts.mode === 'search' && opts.terms.length === 0)) {
    printHelp();
    process.exit(opts.mode === 'help' ? 0 : 1);
  }

  if (opts.mode === 'refs') {
    const id = opts.terms[0];
    if (!id) {
      console.error('请提供标识符，例如: node scripts/find-code.mjs --refs setWasapiExclusive');
      process.exit(1);
    }
    const hits = runRefs(DEFAULT_ROOT, id, opts);
    if (opts.json) {
      console.log(JSON.stringify({ identifier: id, total: hits.length, hits: hits.slice(0, opts.limit * 3) }, null, 2));
      return;
    }
    console.log(`[refs] "${id}" 共 ${hits.length} 处命中（${opts.tests ? '含测试' : '仅生产代码'}）`);
    const grouped = new Map();
    for (const h of hits) {
      if (!grouped.has(h.layer)) grouped.set(h.layer, []);
      grouped.get(h.layer).push(h);
    }
    for (const [layer, list] of grouped) {
      console.log(`\n## ${layer} (${list.length})`);
      for (const item of list.slice(0, opts.limit)) {
        console.log(`  ${item.file}:${item.line}  ${item.preview.slice(0, 100)}`);
      }
      if (list.length > opts.limit) console.log(`  ... 另有 ${list.length - opts.limit} 条（可用 --limit 提高上限）`);
    }
    return;
  }

  const index = buildIndex(DEFAULT_ROOT, opts);

  if (opts.mode === 'map') {
    const screens = [...index.parsedFiles.values()].filter((f) => f.file.includes('/ui/screen/'));
    const giants = [...index.parsedFiles.values()]
      .filter((f) => f.lines >= 1000)
      .sort((a, b) => b.lines - a.lines);
    if (opts.json) {
      console.log(JSON.stringify({ elapsedMs: index.elapsedMs, totalFiles: index.totalFiles, screens: screens.length, giants: giants.map(g => ({ file: g.file, lines: g.lines })) }, null, 2));
      return;
    }
    console.log(`CPPlayer-KMP 动态概览 | 扫描 ${index.totalFiles} 个生产 .kt 文件 (${index.elapsedMs} ms)`);
    console.log(`- 路由数量: ${index.routes.length} | ui/screen 文件: ${screens.length} | i18n 文案条目: ${index.i18n.length}`);
    console.log(`\n超大文件 (>= 1000 行，建议先跑 --outline <文件名>):`);
    for (const g of giants) {
      console.log(`  ${String(g.lines).padStart(5)} 行  ${g.file}`);
    }
    return;
  }

  if (opts.mode === 'route') {
    const q = opts.terms.join(' ').toLowerCase();
    const matched = index.routes.filter((r) =>
      !q ||
      r.route.toLowerCase().includes(q) ||
      (r.screen || '').toLowerCase().includes(q) ||
      (r.doc || '').toLowerCase().includes(q)
    );
    if (opts.json) {
      console.log(JSON.stringify({ total: matched.length, routes: matched.slice(0, opts.limit * 2) }, null, 2));
      return;
    }
    console.log(`[route] 命中 ${matched.length} 条路由 (${index.elapsedMs} ms)`);
    for (const r of matched.slice(0, opts.limit * 2)) {
      console.log(`  AppRoute.${r.route} (AppRoute.kt:${r.routeLine}) -> ${r.target || r.screen || '?'}${r.doc ? ' — ' + r.doc : ''}`);
    }
    return;
  }

  if (opts.mode === 'outline') {
    const targetQ = (opts.terms[0] || '').toLowerCase();
    if (!targetQ) {
      console.error('请提供文件名或片段，例如: node scripts/find-code.mjs --outline AppModel');
      process.exit(1);
    }
    const candidates = [...index.parsedFiles.values()]
      .filter((f) => f.file.toLowerCase().includes(targetQ))
      .sort((a, b) => basename(a.file).length - basename(b.file).length);
    if (candidates.length === 0) {
      console.log(`未找到匹配 "${targetQ}" 的文件`);
      process.exit(1);
    }
    const file = candidates[0];
    if (opts.json) {
      console.log(JSON.stringify(file, null, 2));
      return;
    }
    if (candidates.length > 1) {
      console.log(`候选文件 (${candidates.length}): 展示最匹配项，其余: ${candidates.slice(1, 5).map((c) => basename(c.file)).join(', ')}`);
    }
    console.log(`[outline] ${file.file} (${file.lines} 行, ${file.symbols.length} 个符号, ${index.elapsedMs} ms)`);
    for (const s of file.symbols) {
      const indent = s.depth > 0 ? '  ' : '';
      const span = `L${s.startLine}-L${s.endLine} (${s.endLine - s.startLine + 1}行)`;
      console.log(`${indent}${span.padEnd(18)} [${s.kind}] ${s.name}${s.doc ? ' — ' + s.doc : ''}`);
    }
    return;
  }

  // Default: hybrid search
  const terms = opts.terms;
  const routeHits = index.routes.filter((r) =>
    terms.every((t) => {
      const q = t.toLowerCase();
      return (
        r.route.toLowerCase().includes(q) ||
        (r.screen || '').toLowerCase().includes(q) ||
        (r.doc || '').toLowerCase().includes(q)
      );
    })
  );

  const i18nHits = index.i18n.filter((entry) =>
    terms.every((t) => {
      const q = t.toLowerCase();
      return entry.value.toLowerCase().includes(q) || entry.prop.toLowerCase().includes(q);
    })
  );

  const i18nUsages = findI18nUsages(DEFAULT_ROOT, i18nHits, opts);

  const symbolHits = index.allSymbols
    .map((s) => ({ s, score: scoreSymbol(s, terms) }))
    .filter((x) => x.score > 0)
    .sort((a, b) => b.score - a.score || a.s.startLine - b.s.startLine);

  if (opts.json) {
    console.log(JSON.stringify({
      elapsedMs: index.elapsedMs,
      totalFiles: index.totalFiles,
      routes: routeHits.slice(0, opts.limit),
      i18n: i18nHits.slice(0, opts.limit),
      i18nUsages: i18nUsages.slice(0, opts.limit),
      symbols: symbolHits.slice(0, opts.limit).map((x) => x.s),
    }, null, 2));
    return;
  }

  console.log(`[find-code] "${terms.join(' ')}" | 索引 ${index.totalFiles} 个文件 (${index.elapsedMs} ms)`);

  if (routeHits.length > 0) {
    console.log(`\n## 路由命中 (${routeHits.length})`);
    for (const r of routeHits.slice(0, opts.limit)) {
      console.log(`  AppRoute.${r.route} -> ${r.target || r.screen || '?'}${r.doc ? ' — ' + r.doc : ''}`);
    }
  }

  if (i18nHits.length > 0) {
    console.log(`\n## UI 文案反向定位 (${i18nHits.length} 条文案 -> ${i18nUsages.length} 处代码引用)`);
    for (const e of i18nHits.slice(0, Math.min(6, opts.limit))) {
      console.log(`  ${e.qualified} = "${e.value.slice(0, 60)}" (${e.file}:${e.line})`);
    }
    if (i18nUsages.length > 0) {
      console.log(`  --- 实际 UI/业务引用 ---`);
      for (const u of i18nUsages.slice(0, opts.limit)) {
        console.log(`  ${u.file}:${u.line}  ${u.preview.slice(0, 95)}`);
      }
    }
  }

  if (symbolHits.length > 0) {
    console.log(`\n## 符号 / KDoc 命中 (${symbolHits.length})`);
    for (const { s } of symbolHits.slice(0, opts.limit)) {
      console.log(`  ${s.file}:L${s.startLine}-L${s.endLine} [${s.kind}] ${s.name}${s.doc ? ' — ' + s.doc : ''}`);
    }
    if (symbolHits.length > opts.limit) {
      console.log(`  ... 另有 ${symbolHits.length - opts.limit} 条，可用 --limit ${opts.limit * 2} 或 --layer <app|core|ui> 收窄`);
    }
  }

  if (routeHits.length === 0 && i18nHits.length === 0 && symbolHits.length === 0) {
    console.log('未命中路由、i18n 或符号；可尝试拆短关键词、加 --tests，或用 git grep 搜精确字面量。');
  }
}

const isCli = process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));
if (isCli) {
  main();
}
