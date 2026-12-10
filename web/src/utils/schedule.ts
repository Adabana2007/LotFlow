/** 计划开拍时间规则：最早当前时间 + 30 分钟，最晚 7 天内。 */
export const MIN_SCHEDULE_LEAD_MINUTES = 30
export const MAX_SCHEDULE_LEAD_DAYS = 7

function range(start: number, endExclusive: number): number[] {
  const result: number[] = []
  for (let i = start; i < endExclusive; i += 1) {
    result.push(i)
  }
  return result
}

function startOfDay(date: Date): number {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()
}

function isSameCalendarDay(a: Date, b: Date): boolean {
  return (
    a.getFullYear() === b.getFullYear() &&
    a.getMonth() === b.getMonth() &&
    a.getDate() === b.getDate()
  )
}

/** 计算最早允许的开拍时间（向上取整到整分钟，避免秒数边界抖动）。 */
export function getMinScheduleDate(now = new Date()): Date {
  const target = new Date(now.getTime() + MIN_SCHEDULE_LEAD_MINUTES * 60_000)
  if (target.getSeconds() > 0 || target.getMilliseconds() > 0) {
    target.setMinutes(target.getMinutes() + 1, 0, 0)
  }
  return target
}

/** 计算最晚允许的开拍时间（7 天内）。 */
export function getMaxScheduleDate(now = new Date()): Date {
  return new Date(now.getTime() + MAX_SCHEDULE_LEAD_DAYS * 24 * 60 * 60_000)
}

/** 默认计划开拍时间：当前时间 + 1 小时，向上取整至 5 分钟刻度。 */
export function defaultScheduledStart(now = new Date()): Date {
  const target = new Date(now.getTime() + 60 * 60_000)
  const remainder = target.getMinutes() % 5
  if (remainder !== 0) {
    target.setMinutes(target.getMinutes() + (5 - remainder))
  }
  target.setSeconds(0, 0)
  return target
}

export function normalizeScheduleDate(value: Date | string | null | undefined): Date | null {
  if (!value) return null
  const date = value instanceof Date ? value : new Date(value)
  return Number.isFinite(date.getTime()) ? date : null
}

/** 提交前实时校验计划开拍时间（至少晚于当前 30 分钟，且不超过 7 天）。 */
export function validateScheduledStart(value: Date | string | null | undefined): string | null {
  const date = normalizeScheduleDate(value)
  if (!date) {
    return '请选择计划开拍时间'
  }
  const now = new Date()
  // 预留 30 秒操作缓冲，避免刚卡点选在 30 分钟后点击提交时被秒数误差误拦
  const minTs = now.getTime() + (MIN_SCHEDULE_LEAD_MINUTES * 60 - 30) * 1000
  const maxTs = getMaxScheduleDate(now).getTime()
  if (date.getTime() < minTs) {
    return `计划开拍时间至少需晚于当前时间 ${MIN_SCHEDULE_LEAD_MINUTES} 分钟`
  }
  if (date.getTime() > maxTs) {
    return `计划开拍时间不能晚于 ${MAX_SCHEDULE_LEAD_DAYS} 天后`
  }
  return null
}

/** 为 Element Plus `<el-date-picker type="datetime">` 提供 30 分钟~7 天禁用函数。 */
export function createSchedulePickerGuard(getCurrentValue: () => Date | string | null | undefined) {
  function disabledDate(candidate: Date): boolean {
    const now = new Date()
    const minDay = startOfDay(getMinScheduleDate(now))
    const maxDay = startOfDay(getMaxScheduleDate(now))
    const day = startOfDay(candidate)
    return day < minDay || day > maxDay
  }

  function disabledHours(): number[] {
    const now = new Date()
    const minDate = getMinScheduleDate(now)
    const maxDate = getMaxScheduleDate(now)
    const selected = normalizeScheduleDate(getCurrentValue()) || minDate
    const blocked = new Set<number>()
    if (isSameCalendarDay(selected, minDate)) {
      for (const h of range(0, minDate.getHours())) blocked.add(h)
    }
    if (isSameCalendarDay(selected, maxDate)) {
      for (const h of range(maxDate.getHours() + 1, 24)) blocked.add(h)
    }
    return [...blocked]
  }

  function disabledMinutes(selectedHour: number): number[] {
    const now = new Date()
    const minDate = getMinScheduleDate(now)
    const maxDate = getMaxScheduleDate(now)
    const selected = normalizeScheduleDate(getCurrentValue()) || minDate
    const blocked = new Set<number>()
    if (isSameCalendarDay(selected, minDate) && selectedHour === minDate.getHours()) {
      for (const m of range(0, minDate.getMinutes())) blocked.add(m)
    }
    if (isSameCalendarDay(selected, maxDate) && selectedHour === maxDate.getHours()) {
      for (const m of range(maxDate.getMinutes() + 1, 60)) blocked.add(m)
    }
    return [...blocked]
  }

  return {
    disabledDate,
    disabledHours,
    disabledMinutes,
  }
}
