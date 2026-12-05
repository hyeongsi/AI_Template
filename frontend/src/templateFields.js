const tokens = /\\(\[)|\[([^\[\]\n]+)\]/g;

export function templateFields(prompt) {
  return [...new Set([...prompt.matchAll(tokens)].filter(match => match[2] !== undefined).map(match => match[2]))];
}

export function fieldValue(values, key) {
  return Object.hasOwn(values, key) && typeof values[key] === 'string' ? values[key] : '';
}

export function fillMissingFields(values, fields) {
  const next = {...values};
  for (const field of fields) if (!fieldValue(values, field).trim()) Object.defineProperty(next, field, {value:'미정', writable:true, enumerable:true, configurable:true});
  return next;
}

export function renderTemplate(prompt, values) {
  return prompt.replace(tokens, (token, escaped, key) => escaped || fieldValue(values, key).trim() || token);
}

export function withCompletionCriteria(prompt, criteria, include) {
  return include && criteria?.trim() ? prompt + '\n\n# 추가 완료 기준\n' + criteria.trim() : prompt;
}
