import React, {useState} from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';

function CodeBlock({children}) {
  const [status, setStatus] = useState('코드 복사');
  async function copy() {
    try {
      const text = React.isValidElement(children) ? String(children.props.children ?? '').replace(/\n$/, '') : String(children ?? '');
      await navigator.clipboard.writeText(text);
      setStatus('복사됨');
    } catch { setStatus('복사 실패'); }
  }
  return <div className="code-block"><div className="code-toolbar"><span>코드</span><button type="button" onClick={copy}>{status}</button></div><pre>{children}</pre></div>;
}

export default function AssistantMessage({text, showImages = true}) {
  return <div className="markdown"><ReactMarkdown remarkPlugins={[remarkGfm]} components={{pre:CodeBlock, a:({node, ...props}) => <a {...props} target="_blank" rel="noopener noreferrer"/>, table:({node, ...props}) => <div className="table-scroll"><table {...props}/></div>, ...(!showImages && {img:({alt}) => <span>{alt || '이미지'}</span>})}}>{text}</ReactMarkdown></div>;
}
