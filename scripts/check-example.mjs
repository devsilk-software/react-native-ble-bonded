// The example app is the app the getting-started guide builds: its code blocks, in order, must be example/src/App.tsx.
import { readFileSync } from 'node:fs'

const guide = readFileSync(new URL('../docs/guide/getting-started.md', import.meta.url), 'utf8')
const app = readFileSync(new URL('../example/src/App.tsx', import.meta.url), 'utf8')

const blocks = [...guide.matchAll(/```tsx\n([\s\S]*?)```/g)].map(([, code]) => code)
const code = app.slice(app.indexOf('\n') + 1)

if (code !== blocks.join('\n')) {
  console.error(
    "example/src/App.tsx is no longer the app in docs/guide/getting-started.md. Change both together: the guide's tsx blocks, in order, after the first comment line."
  )
  process.exit(1)
}
console.log('The example is the getting-started app.')
