import { describe, expect, it } from 'vitest'
import { githubFileUrl } from '../api/client'
import { sanitizeSvg } from './sanitize'

const svg = (inner: string) => `<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink">${inner}</svg>`

describe('sanitizeSvg', () => {
  it('keeps github.com links and opens them in a new tab', () => {
    const out = sanitizeSvg(svg('<a href="https://github.com/acme/shop/blob/abc/pom.xml"><rect width="10" height="10"/></a>'))

    expect(out).toContain('href="https://github.com/acme/shop/blob/abc/pom.xml"')
    expect(out).toContain('target="_blank"')
    expect(out).toContain('rel="noopener noreferrer"')
  })

  it('removes links to any other host or scheme', () => {
    const out = sanitizeSvg(
      svg(
        '<a href="https://evil.example.com/x"><text>a</text></a>' +
          '<a xlink:href="javascript:alert(1)"><text>b</text></a>' +
          '<a href="https://github.com.evil.io/x"><text>c</text></a>',
      ),
    )

    expect(out).not.toContain('evil')
    expect(out).not.toContain('javascript:')
  })

  it('strips scripts and event handlers', () => {
    const out = sanitizeSvg(svg('<script>alert(1)</script><rect onload="alert(2)" onclick="x()" width="1"/><foreignObject><img src=x onerror=alert(3)></foreignObject>'))

    expect(out).not.toMatch(/script|onload|onclick|onerror|alert/)
  })
})

describe('githubFileUrl', () => {
  const sha = '0123456789abcdef0123456789abcdef01234567'

  it('builds commit-pinned permalinks with encoded segments', () => {
    expect(githubFileUrl('acme/shop', sha, 'a b/c#d.java')).toBe(`https://github.com/acme/shop/blob/${sha}/a%20b/c%23d.java`)
  })

  it('refuses suspicious inputs', () => {
    expect(githubFileUrl('evil.com/x/y', sha, 'p')).toBeNull()
    expect(githubFileUrl('acme/shop', 'main', 'p')).toBeNull()
  })
})
