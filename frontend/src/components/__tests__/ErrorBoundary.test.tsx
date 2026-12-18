import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ErrorBoundary } from '../ErrorBoundary'
import { isStaleBundleError } from '../../lib/errors'

let shouldThrow = true
function Boom() {
  if (shouldThrow) throw new Error('render failed: secret internal detail')
  return <p>iyileşti</p>
}

afterEach(() => vi.restoreAllMocks())

describe('ErrorBoundary', () => {
  it('beyaz ekran yerine kurtarma ekranı gösterir, iç ayrıntıyı sızdırmaz ve tekrar denemeye izin verir', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {})
    shouldThrow = true
    render(<ErrorBoundary><Boom /></ErrorBoundary>)

    expect(screen.getByRole('alert')).toHaveTextContent('Bir şeyler ters gitti')
    expect(screen.queryByText(/secret internal detail/)).not.toBeInTheDocument()

    shouldThrow = false
    await userEvent.click(screen.getByRole('button', { name: 'Tekrar dene' }))
    expect(screen.getByText('iyileşti')).toBeInTheDocument()
  })

  it('yeni sürüm sonrası eksik kod parçasını tanır', () => {
    expect(isStaleBundleError(new TypeError('Failed to fetch dynamically imported module: /assets/x.js'))).toBe(true)
    expect(isStaleBundleError(new Error('başka hata'))).toBe(false)
  })
})
