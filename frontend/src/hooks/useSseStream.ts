import { useCallback, useEffect, useRef, useState } from 'react';
import { fetchEventSource } from '@microsoft/fetch-event-source';
import { getStoredToken, setStoredToken } from '../lib/api';

interface SseRequestOptions {
  url: string;
  body: unknown;
  onEvent: (event: string, data: unknown) => void;
}

interface UseSseStreamReturn {
  isStreaming: boolean;
  start: (options: SseRequestOptions) => Promise<void>;
  cancel: () => void;
}

/**
 * 基于 @microsoft/fetch-event-source 的 POST SSE 流封装：
 * - 携带 Authorization: Bearer <token> 发送 POST
 * - 非 2xx 响应解析后端 Result.message 抛出
 * - onerror 直接抛出异常以禁用库默认的无限重试
 * - 支持主动 cancel() 中止流
 */
export function useSseStream(): UseSseStreamReturn {
  const [isStreaming, setIsStreaming] = useState(false);
  const controllerRef = useRef<AbortController | null>(null);

  const cancel = useCallback(() => {
    controllerRef.current?.abort();
    controllerRef.current = null;
    setIsStreaming(false);
  }, []);

  useEffect(() => {
    return () => {
      controllerRef.current?.abort();
      controllerRef.current = null;
    };
  }, []);

  const start = useCallback(
    async ({ url, body, onEvent }: SseRequestOptions) => {
      controllerRef.current?.abort();
      const ctrl = new AbortController();
      controllerRef.current = ctrl;
      setIsStreaming(true);

      try {
        await fetchEventSource(url, {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            Accept: 'text/event-stream',
            Authorization: `Bearer ${getStoredToken() ?? ''}`,
          },
          body: JSON.stringify(body),
          signal: ctrl.signal,
          openWhenHidden: true,
          async onopen(response) {
            if (!response.ok) {
              let message = `请求失败（HTTP ${response.status}）`;
              try {
                const errBody = (await response.json()) as { message?: string };
                if (errBody?.message) message = errBody.message;
              } catch {
                // 非 JSON 响应时保留默认提示
              }
              if (response.status === 401) {
                setStoredToken(null);
                window.location.href = '/login';
              }
              throw new Error(message);
            }
            const contentType = response.headers.get('content-type') || '';
            if (!contentType.includes('text/event-stream')) {
              throw new Error('服务端未返回流式事件（text/event-stream）');
            }
          },
          onmessage(ev) {
            const eventName = ev.event || 'message';
            let parsed: unknown = ev.data;
            if (typeof ev.data === 'string' && ev.data.length > 0) {
              try {
                parsed = JSON.parse(ev.data);
              } catch {
                parsed = { content: ev.data };
              }
            }
            onEvent(eventName, parsed);
          },
          onerror(err) {
            throw err;
          },
        });
      } catch (err) {
        if (ctrl.signal.aborted) {
          return;
        }
        throw err instanceof Error ? err : new Error(String(err));
      } finally {
        if (controllerRef.current === ctrl) {
          controllerRef.current = null;
          setIsStreaming(false);
        }
      }
    },
    [],
  );

  return { isStreaming, start, cancel };
}
