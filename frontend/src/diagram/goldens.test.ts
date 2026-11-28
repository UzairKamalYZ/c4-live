// Contract test: every Mermaid file the backend compiler produces for the golden fixture must
// parse with the same mermaid.js the UI renders with. Regenerate goldens in the backend with
// ./mvnw test -Dtest=CompilerGoldenTest -Darchlens.updateGolden=true
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import mermaid from 'mermaid'
import { beforeAll, describe, expect, it } from 'vitest'

const root = join(__dirname, '../../../backend/src/test/resources/golden/shop')
// diagrams per view, and the colour-coded history diff diagrams
const files = ['mermaid', 'diff'].flatMap((sub) =>
  readdirSync(join(root, sub))
    .filter((f) => f.endsWith('.mmd'))
    .sort()
    .map((f) => `${sub}/${f}`),
)

describe('backend Mermaid goldens', () => {
  beforeAll(() => mermaid.initialize({ startOnLoad: false, securityLevel: 'strict' }))

  it('exist', () => {
    expect(files.length).toBeGreaterThanOrEqual(8)
  })

  it.each(files)('%s parses', async (file) => {
    const text = readFileSync(join(root, file), 'utf8')
    await expect(mermaid.parse(text)).resolves.toBeTruthy()
  })
})
