import React, {useEffect, useState} from 'react';
import {runCounts} from './runCounts';

export default function DashboardRuns({onOpen}) {
  const [runs, setRuns] = useState(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    let stopped = false, timer;
    async function refresh() {
      try {
        const response = await fetch('/api/run-summary', {signal:controller.signal});
        if (!response.ok) throw new Error();
        const data = await response.json();
        if (!stopped) {setRuns(Object.values(data)); setFailed(false);}
      } catch (error) { if (!stopped && error.name !== 'AbortError') setFailed(true); }
      if (!stopped) timer = setTimeout(refresh, 5000);
    }
    refresh();
    return () => {stopped = true; clearTimeout(timer); controller.abort();};
  }, []);
  const {active, attention} = runCounts(runs || []);
  return <button type="button" onClick={() => onOpen(failed || !runs ? 'all' : attention ? 'attention' : active ? 'active' : 'all')}><span>◷</span><strong>{failed ? '상태 확인 실패' : runs ? `${active}건 진행 중` : '확인 중'}</strong><small>{failed ? '작업 관리에서 다시 확인' : runs ? `확인 필요 ${attention}건 · 작업 관리 열기` : 'Codex 작업 상태'}</small></button>;
}
