import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'
import { RichText } from '../RichText'

const renderText = (text: string) =>
  render(
    <MemoryRouter>
      <RichText text={text} />
    </MemoryRouter>,
  )

describe('RichText', () => {
  it('HTML\'i yorumlamaz, düz metin olarak gösterir', () => {
    const { container } = renderText('<img src=x onerror=alert(1)>')
    expect(container.querySelector('img')).toBeNull()
    expect(screen.getByText('<img src=x onerror=alert(1)>')).toBeInTheDocument()
  })

  it('http(s) bağlantılarını güvenli rel ile linkler', () => {
    renderText('bak https://example.com/a?b=1.')
    const link = screen.getByRole('link')
    expect(link).toHaveAttribute('href', 'https://example.com/a?b=1')
    expect(link).toHaveAttribute('rel', expect.stringContaining('noopener'))
  })

  it('javascript: şemasını asla linke çevirmez', () => {
    renderText('javascript:alert(1)')
    expect(screen.queryByRole('link')).toBeNull()
  })

  it('@etiketleri profile bağlar', () => {
    renderText('selam @ayse_1')
    expect(screen.getByRole('link', { name: '@ayse_1' })).toHaveAttribute('href', '/u/ayse_1')
  })
})
