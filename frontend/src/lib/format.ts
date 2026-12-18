const rtf = new Intl.RelativeTimeFormat('tr', { numeric: 'auto' })
const dateFmt = new Intl.DateTimeFormat('tr', { day: 'numeric', month: 'short', year: 'numeric' })
const timeFmt = new Intl.DateTimeFormat('tr', { hour: '2-digit', minute: '2-digit' })

const UNITS: [Intl.RelativeTimeFormatUnit, number][] = [
  ['year', 31_536_000],
  ['month', 2_592_000],
  ['week', 604_800],
  ['day', 86_400],
  ['hour', 3_600],
  ['minute', 60],
]

export function relativeTime(iso: string, now: Date = new Date()): string {
  const seconds = Math.round((new Date(iso).getTime() - now.getTime()) / 1000)
  const abs = Math.abs(seconds)
  if (abs < 45) return 'şimdi'
  for (const [unit, size] of UNITS) {
    if (abs >= size || unit === 'minute') {
      if (unit === 'week' || unit === 'month' || unit === 'year') return dateFmt.format(new Date(iso))
      return rtf.format(Math.round(seconds / size), unit)
    }
  }
  return dateFmt.format(new Date(iso))
}

export function clockTime(iso: string): string {
  return timeFmt.format(new Date(iso))
}

export function fullDate(iso: string): string {
  return dateFmt.format(new Date(iso))
}

export function compactNumber(n: number): string {
  return new Intl.NumberFormat('tr', { notation: 'compact', maximumFractionDigits: 1 }).format(n)
}

export function newClientId(): string {
  return crypto.randomUUID().replaceAll('-', '')
}
