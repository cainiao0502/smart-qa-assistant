const PLACEHOLDER_PATTERN = /\{\{([^{}]+)\}\}/g

/**
 * 提取模板中的占位符名称（去重、保留出现顺序）。
 */
export function extractPlaceholders(content) {
  const names = []
  const seen = new Set()
  if (!content) {
    return names
  }
  let match
  PLACEHOLDER_PATTERN.lastIndex = 0
  while ((match = PLACEHOLDER_PATTERN.exec(content)) !== null) {
    const name = match[1].trim()
    if (name && !seen.has(name)) {
      seen.add(name)
      names.push(name)
    }
  }
  return names
}

/**
 * 返回模板中缺失的必需占位符。仅用于发布前的客户端提示，最终以后端校验为准。
 */
export function missingPlaceholders(content, required = []) {
  const found = new Set(extractPlaceholders(content))
  return required.filter((name) => !found.has(name))
}

/**
 * 返回模板中不在允许清单内的占位符（多为拼写错误）。
 */
export function unknownPlaceholders(content, allowed = []) {
  const allowedSet = new Set(allowed)
  return extractPlaceholders(content).filter((name) => !allowedSet.has(name))
}