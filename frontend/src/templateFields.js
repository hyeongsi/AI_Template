const tokens = /\\(\[)|\[([^\[\]\n]+)\]/g;

export function templateFields(prompt) {
  return [...new Set([...prompt.matchAll(tokens)].filter(match => match[2] !== undefined).map(match => match[2]))];
}

export function fieldValue(values, key) {
  return Object.hasOwn(values, key) && typeof values[key] === 'string' ? values[key] : '';
}

export function renderTemplate(prompt, values) {
  return prompt.replace(tokens, (token, escaped, key) => escaped || fieldValue(values, key).trim() || token);
}
