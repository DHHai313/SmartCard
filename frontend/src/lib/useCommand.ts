import { useEffect, useState } from 'react';
import { api } from './api';

export type CommandStatus = {
  id: number;
  kind: string;
  status: 'PENDING' | 'CLAIMED' | 'DONE' | 'FAILED' | 'EXPIRED';
  note: string | null;
  patientCode: string | null;
  code: string | null;
};

/** Hỏi trạng thái lệnh mỗi giây cho tới khi lệnh kết thúc (DONE / FAILED / EXPIRED). */
export function useCommand(id: number | null) {
  const [command, setCommand] = useState<CommandStatus | null>(null);
  const [pollError, setPollError] = useState('');

  useEffect(() => {
    setCommand(null);
    setPollError('');
    if (!id) return;
    let stopped = false;
    let timer = 0;

    const ask = async () => {
      try {
        const c = await api.get<CommandStatus>(`/desk/commands/${id}`);
        if (stopped) return;
        setPollError('');
        setCommand(c);
        if (c.status !== 'PENDING' && c.status !== 'CLAIMED') return;
      } catch (e) {
        if (stopped) return;
        setPollError((e as Error).message);
      }
      if (!stopped) timer = window.setTimeout(ask, 1000);
    };

    ask();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [id]);

  return { command, pollError };
}
