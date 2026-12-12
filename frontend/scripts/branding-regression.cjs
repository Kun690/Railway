/* Offline tests: transpile the actual avatar helper with the installed TypeScript dependency.
 * The SVG import is substituted with its local data URL; no browser, API or database is used.
 */
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const ts = require('typescript')
const root = path.resolve(__dirname, '..')
const svg = fs.readFileSync(path.join(root, 'src/assets/default-avatar.svg'), 'utf8')
const localAvatar = `data:image/svg+xml;base64,${Buffer.from(svg).toString('base64')}`
const source = fs.readFileSync(path.join(root, 'src/utils/avatar.ts'), 'utf8')
const compiled = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2020, esModuleInterop: true }
}).outputText
const exported = {}
new Function('require', 'exports', compiled)(name => {
  assert.equal(name, '@/assets/default-avatar.svg')
  return localAvatar
}, exported)
const { resolveAvatar } = exported
let cases = 0
const check = (input, expected) => { assert.equal(resolveAvatar(input), expected); cases++ }
for (const input of [undefined, null, '', '   ']) check(input, localAvatar)
const legacyPath = '/avatar/1715497260032278568/11772551_legacy_1715497259.png!avatar100'
for (const prefix of ['https:', 'http:', '']) check(`${prefix}//foruda.gitee.com${legacyPath}`, localAvatar)
check(` https://foruda.gitee.com${legacyPath}?size=100 `, localAvatar)
for (const input of [
  '/uploads/my-avatar.png',
  'https://example.test/avatar.png',
  'https://foruda.gitee.com/avatar/another-account/avatar.png',
  `https://example.test${legacyPath}`,
  'data:image/png;base64,AA==',
  'http://[invalid-url'
]) check(input, input)
assert.match(svg, />lkl<\/text>/)
assert.doesNotMatch(svg, /<script|<image|href=/i)
const bindings = [
  ['src/components/Layout/LayoutIndex.vue', 1],
  ['src/views/AccountView.vue', 1],
  ['src/views/Transfer/component/UserCard.vue', 2],
  ['src/views/Community/component/SocialUserControls.vue', 1]
]
for (const [file, count] of bindings) {
  const text = fs.readFileSync(path.join(root, file), 'utf8')
  assert.equal((text.match(/:src="resolveAvatar\(/g) || []).length, count, file)
}
const pkg = JSON.parse(fs.readFileSync(path.join(root, 'package.json'), 'utf8'))
assert.match(pkg.scripts['create-api'], /--input http:\/\/127\.0\.0\.1:8080\/palm\/bank\/v2\/api-docs /)
const indexHtml = fs.readFileSync(path.join(root, 'index.html'), 'utf8')
assert.match(indexHtml, /<title>AI 云账户系统 · lkl<\/title>/)
assert.match(indexHtml, /<link rel="icon" type="image\/svg\+xml" href="\/src\/assets\/default-avatar.svg">/)
assert.doesNotMatch(indexHtml, /favicon\.ico|logo\.svg/)
const layout = fs.readFileSync(path.join(root, 'src/components/Layout/LayoutIndex.vue'), 'utf8')
assert.match(layout, /<el-menu-item index="project">AI 助手<\/el-menu-item>/)
assert.doesNotMatch(layout, /项目平台/)
console.log(`BRANDING_REGRESSION_PASS: ${cases} avatar cases; 5 UI bindings, local SVG, page title, favicon and local API generation target verified.`)
