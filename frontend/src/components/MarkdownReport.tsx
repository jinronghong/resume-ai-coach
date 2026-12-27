import { memo } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';

interface MarkdownReportProps {
  content: string;
}

/**
 * 剥离大模型输出最外层可能包裹的 ```markdown / ``` 代码围栏。
 * 兼容流式过程中刚收到 ```markdown（含部分语言名）但尚未换行的场景，避免代码块闪烁。
 */
export function cleanMarkdownContent(raw: string): string {
  let text = raw.replace(/^﻿/, '').trimStart();
  if (!text.startsWith('```')) return raw;

  // 流式刚开始只吐出了 ``` 或 ```mark 等不完整语言标识，暂时视为围栏头不渲染
  if (/^```[A-Za-z]{0,8}$/.test(text)) {
    return '';
  }

  const openMatch = text.match(/^```(?:markdown|md)?[ \t]*(?:\r?\n|$)/i);
  if (openMatch) {
    text = text.slice(openMatch[0].length);
    // 剥离末尾闭合围栏（仅在末尾单独成行时移除，兼容尾部换行）
    text = text.replace(/\r?\n```[ \t]*(?:\r?\n)?$/, '');
    if (text.trim() === '```') {
      text = '';
    }
  }
  return text;
}

export const MarkdownReport = memo(function MarkdownReport({ content }: MarkdownReportProps) {
  const cleaned = cleanMarkdownContent(content);
  return (
    <div className="markdown-body">
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        components={{
          table({ children }) {
            return (
              <div className="table-wrap overflow-x-auto">
                <table className="min-w-full">{children}</table>
              </div>
            );
          },
        }}
      >
        {cleaned}
      </ReactMarkdown>
    </div>
  );
});
