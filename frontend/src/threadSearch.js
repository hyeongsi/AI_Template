export function filterThreads(threads, query) {
  const search = query.trim().toLocaleLowerCase();
  return threads.filter(thread => [thread.name, thread.preview, thread.cwd].some(value => (value || '').toLocaleLowerCase().includes(search)));
}
