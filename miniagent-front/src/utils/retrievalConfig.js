/**
 * 每 KB 检索配置表单的纯函数。
 *
 * 约定：`fields` 是 [{ key, label, type, ... }]；`overrides` 是后端返回的 KB 行
 * （字段为 null 表示继承）；`effective` 是合并后的实际值；`global` 是全局默认。
 */

export function buildInheritState(fields, overrides = {}) {
  const state = {}
  fields.forEach((field) => {
    state[field.key] = overrides?.[field.key] == null
  })
  return state
}

export function buildFormState(fields, overrides = {}, global = {}) {
  const state = {}
  fields.forEach((field) => {
    const override = overrides?.[field.key]
    const fallback = global?.[field.key]
    if (override != null) {
      state[field.key] = override
    } else if (fallback != null) {
      state[field.key] = fallback
    } else {
      state[field.key] = field.type === 'boolean' ? false : 0
    }
  })
  return state
}

export function buildRetrievalPayload(fields, form, inherit) {
  const payload = {}
  fields.forEach((field) => {
    payload[field.key] = inherit[field.key] ? null : form[field.key]
  })
  return payload
}

export function formatConfigValue(value) {
  if (value == null) {
    return '继承'
  }
  if (typeof value === 'boolean') {
    return value ? '开' : '关'
  }
  return String(value)
}