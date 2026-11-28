import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Violation } from '../api/client'
import DriftPanel from './DriftPanel'

const SHA = '0123456789abcdef0123456789abcdef01234567'
const v = (ruleId: string, severity: Violation['severity'], from: string, to: string, evidence: string[] = []): Violation => ({
  ruleId, severity, from, to, evidence, suggestedFix: `fix ${ruleId}`,
})
const violations = [
  v('no-shared-database', 'high', 'inventory-service, order-service', 'orders-db', ['order-service/src/main/resources/application.yml']),
  v('domain-independence', 'high', 'com.acme.order.domain', 'org.springframework'),
  v('no-cycles', 'medium', 'com.acme.order.domain', 'com.acme.order.infrastructure'),
  v('archlens-config', 'low', '', ''),
]

describe('DriftPanel', () => {
  it('lists violations with counts per severity and filters them', async () => {
    render(<DriftPanel violations={violations} repo="acme/shop" sha={SHA} />)

    expect(screen.getByText('4 violations')).toBeInTheDocument()
    expect(screen.getAllByTestId('violation')).toHaveLength(4)
    expect(screen.getByRole('button', { name: 'high (2)' })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'medium (1)' }))
    expect(screen.getAllByTestId('violation')).toHaveLength(1)
    expect(screen.getByText('fix no-cycles')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'all (4)' }))
    expect(screen.getAllByTestId('violation')).toHaveLength(4)
  })

  it('links evidence to commit-pinned GitHub files', () => {
    render(<DriftPanel violations={violations} repo="acme/shop" sha={SHA} />)

    expect(screen.getByRole('link', { name: /application\.yml/ })).toHaveAttribute(
      'href',
      `https://github.com/acme/shop/blob/${SHA}/order-service/src/main/resources/application.yml`,
    )
  })

  it('says so when there is no drift', () => {
    render(<DriftPanel violations={[]} repo="acme/shop" sha={SHA} />)

    expect(screen.getByText('no violations')).toBeInTheDocument()
    expect(screen.queryByRole('group', { name: 'Severity filter' })).not.toBeInTheDocument()
  })
})
