import { describe, expect, it, vi } from 'vitest'
import { wireLinks } from './MermaidDiagram'

describe('wireLinks', () => {
  it('links only known names to github.com and only once', () => {
    const root = document.createElement('div')
    root.innerHTML = '<svg><g><text>Order service</text></g><g><text>Other</text></g><g><text>Evil</text></g></svg>'
    const links = { 'Order service': 'https://github.com/a/b/blob/c/pom.xml', Evil: 'https://evil.example/x' }

    expect(wireLinks(root, links)).toBe(1)
    expect(wireLinks(root, links)).toBe(0) // idempotent

    const open = vi.spyOn(window, 'open').mockReturnValue(null)
    root.querySelector<SVGGElement>('[role="link"]')!.dispatchEvent(new MouseEvent('click'))
    expect(open).toHaveBeenCalledWith('https://github.com/a/b/blob/c/pom.xml', '_blank', 'noopener,noreferrer')
    expect(root.querySelectorAll('[role="link"]')).toHaveLength(1)
  })
})
