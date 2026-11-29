import React, { useEffect, useState } from 'react';

export default function MenuSettings({ menus, onSave }) {
  const [draft, setDraft] = useState(menus);
  const [message, setMessage] = useState('');
  useEffect(() => setDraft(menus), [menus]);
  function update(index, changes) { setDraft(draft.map((menu, i) => i === index ? {...menu, ...changes} : menu)); setMessage(''); }
  function move(index, offset) { const next = [...draft]; const target = index + offset; if (target < 0 || target >= next.length) return; [next[index], next[target]] = [next[target], next[index]]; setDraft(next); setMessage(''); }
  async function save(event) { event.preventDefault(); try { await onSave(draft); setMessage('메뉴 설정을 저장했습니다.'); } catch { setMessage('저장하지 못했습니다. 서버 연결을 확인해 주세요.'); } }
  return <section className="panel menu-settings"><h2>메뉴 관리</h2><p className="muted">메뉴 이름과 순서를 바꾸고 필요한 메뉴만 표시하세요. 설정 메뉴는 항상 표시됩니다.</p><form onSubmit={save}><div className="menu-list">{draft.map((menu, index) => <div className="menu-row" key={menu.id}><span className="menu-icon">{menu.icon}</span><label><span className="sr-only">{menu.id} 메뉴 이름</span><input maxLength="30" required value={menu.label} onChange={e => update(index, {label: e.target.value})}/></label><label className="switch"><input type="checkbox" disabled={menu.id === 'settings'} checked={menu.visible} onChange={e => update(index, {visible: e.target.checked})}/> 표시</label><div className="order"><button type="button" aria-label={`${menu.label} 위로 이동`} disabled={index === 0} onClick={() => move(index,-1)}>↑</button><button type="button" aria-label={`${menu.label} 아래로 이동`} disabled={index === draft.length-1} onClick={() => move(index,1)}>↓</button></div></div>)}</div><div className="menu-footer"><button className="primary">변경사항 저장</button><span role="status">{message}</span></div></form></section>;
}
