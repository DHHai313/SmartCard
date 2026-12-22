import { useEffect, useState } from 'react';
import { api } from './api';

export type Station = { id: number; name: string };
const EVENT_NAME = 'smedicard:station-changed';

/** Nhân viên/Admin chọn quầy một lần, trình duyệt nhớ lại qua localStorage và đồng bộ giữa các thành phần. */
export function useStation(disabled = false) {
  const [stationId, setStationId] = useState(() => Number(localStorage.getItem('station')) || 0);
  const [stations, setStations] = useState<Station[]>([]);

  useEffect(() => {
    api
      .get<Station[]>('/desk/stations')
      .then((list) => {
        setStations(list);
        setStationId((old) => (list.some((s) => s.id === old) ? old : (list[0]?.id ?? 0)));
      })
      .catch(() => setStations([]));
  }, []);

  useEffect(() => {
    const onSync = () => {
      const next = Number(localStorage.getItem('station')) || 0;
      setStationId(next);
    };
    window.addEventListener(EVENT_NAME, onSync);
    return () => window.removeEventListener(EVENT_NAME, onSync);
  }, []);

  function selectStation(nextId: number) {
    setStationId(nextId);
    if (nextId) {
      localStorage.setItem('station', String(nextId));
      window.dispatchEvent(new Event(EVENT_NAME));
    }
  }

  useEffect(() => {
    if (stationId) localStorage.setItem('station', String(stationId));
  }, [stationId]);

  const stationName = stations.find((s) => s.id === stationId)?.name ?? 'Chưa chọn quầy';

  const picker = (
    <label className="station-picker">
      Quầy làm việc
      <select
        value={stationId}
        disabled={disabled || stations.length === 0}
        onChange={(e) => selectStation(Number(e.target.value))}
      >
        {stations.length === 0 && <option value={0}>Chưa có quầy</option>}
        {stations.map((s) => (
          <option key={s.id} value={s.id}>
            {s.name}
          </option>
        ))}
      </select>
    </label>
  );

  return { stationId, stationName, stations, selectStation, picker };
}
