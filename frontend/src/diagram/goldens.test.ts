// Contract test: every Mermaid file the backend compiler produces for the golden fixture must
// parse with the same mermaid.js the UI renders with. Regenerate goldens in the backend with
// ./mvnw test -Dtest=CompilerGoldenTest -Darchlens.updateGolden=true
import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import mermaid from 'mermaid'
import { beforeAll, describe, expect, it } from 'vitest'

const dir = join(__dirname, '../../../backend/src/test/resources/golden/shop/mermaid')
const files = readdirSync(dir).filter((f) => f.endsWith('.mmd')).sort()

describe('backend Mermaid goldens', () => {
  beforeAll(() => mermaid.initialize({ startOnLoad: false, securityLevel: 'strict' }))

  it('exist', () => {
    expect(files.length).toBeGreaterThanOrEqual(4)
  })

  it.each(files)('%s parses', async (file) => {
    const text = readFileSync(join(dir, file), 'utf8')
    await expect(mermaid.parse(text)).resolves.toBeTruthy()
  })
})
