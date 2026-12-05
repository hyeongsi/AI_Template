export const taskDraftKey = id => 'ai-workspace:task-draft:' + id;

export function readTaskDraft(storage, id) {
  const value = JSON.parse(storage.getItem(taskDraftKey(id)) || 'null');
  return value && typeof value.title === 'string' && typeof value.prompt === 'string' ? value : null;
}

export function hasUnsavedTaskDraft(task, getStorage = () => sessionStorage) {
  try {
    const draft = readTaskDraft(getStorage(), task.id);
    return !!draft && (draft.title !== task.title || draft.prompt !== task.prompt);
  } catch { return false; }
}
