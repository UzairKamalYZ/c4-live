import DOMPurify from 'dompurify'

const ALLOWED_LINK = /^https:\/\/github\.com\//

let purifier: ReturnType<typeof DOMPurify> | null = null

function instance() {
  if (purifier) return purifier
  purifier = DOMPurify(window)
  purifier.addHook('afterSanitizeAttributes', (node) => {
    if (node.nodeName.toLowerCase() !== 'a') return
    const href = node.getAttribute('href') ?? node.getAttribute('xlink:href')
    if (href && ALLOWED_LINK.test(href)) {
      node.setAttribute('href', href)
      node.setAttribute('target', '_blank')
      node.setAttribute('rel', 'noopener noreferrer')
    } else {
      node.removeAttribute('href')
      node.removeAttribute('xlink:href')
    }
  })
  return purifier
}

/**
 * Sanitises Mermaid's SVG before it touches the DOM: scripts, event handlers and foreign
 * content are stripped, and the only links that survive point to github.com.
 */
export function sanitizeSvg(svg: string): string {
  return instance().sanitize(svg, {
    USE_PROFILES: { svg: true, svgFilters: true },
    ADD_ATTR: ['target'],
  })
}
