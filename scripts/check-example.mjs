// The example app is the app the getting-started guide builds: its code blocks, in order, must be example/src/App.tsx.
import { readFileSync } from 'node:fs'

const read = (path) => readFileSync(new URL(path, import.meta.url), 'utf8').replaceAll('\r\n', '\n')
const guide = read('../docs/guide/getting-started.md')
const app = read('../example/src/App.tsx')

const blocks = [...guide.matchAll(/```tsx[^\n]*\n([\s\S]*?)```/g)].map(([, code]) => code)
// Its first line, a comment, says where the app comes from.
const code = app.startsWith('//') ? app.slice(app.indexOf('\n') + 1) : app

if (code !== blocks.join('\n')) {
  console.error(
    "example/src/App.tsx is no longer the app in docs/guide/getting-started.md. Change both together: the guide's tsx blocks, in order, after the first comment line."
  )
  process.exit(1)
}
console.log('The example is the getting-started app.')
