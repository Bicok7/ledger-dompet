import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { parseDate } from '@internationalized/date';
import { CalendarDays, ChevronLeft, ChevronRight } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import {
  Button,
  Calendar,
  CalendarCell,
  CalendarGrid,
  DateInput,
  DatePicker,
  DateSegment,
  Dialog,
  FieldError,
  Group,
  Heading,
  I18nProvider,
  Label,
  Popover,
} from 'react-aria-components';
import { Link, useNavigate } from 'react-router';
import { Badge, ErrorAlert, Loading, PageHead } from '../../components/ui';
import { ApiError, type ReconciliationRun } from '../../lib/api';
import { formatBusinessDate, formatDateTime, todayInJakarta } from '../../lib/dates';
import { useSignedIn } from '../../lib/session';

export function RunBadge({ run }: { run: ReconciliationRun }) {
  if (!run.invariants_ok) return <Badge tone="error">Invarian gagal</Badge>;
  if (run.needs_review > 0) return <Badge tone="warning">{run.needs_review} perlu dicek</Badge>;
  if (run.auto_fixed > 0) return <Badge tone="warning">{run.auto_fixed} dibukukan otomatis</Badge>;
  return <Badge tone="success">Cocok</Badge>;
}

export const TRIGGER_LABEL: Record<string, string> = { JADWAL: 'Terjadwal', MANUAL: 'Manual' };

export function Reconciliations() {
  const { api } = useSignedIn();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [date, setDate] = useState(() => todayInJakarta(-1));

  const runs = useQuery({
    queryKey: ['admin', 'runs'],
    queryFn: () => api.get<{ today: string; runs: ReconciliationRun[] }>('/api/v1/admin/reconciliations'),
  });

  const start = useMutation({
    mutationFn: (day: string) => api.post<{ id: number }>('/api/v1/admin/reconciliations', { date: day }),
    onSuccess: async ({ id }) => {
      await queryClient.invalidateQueries({ queryKey: ['admin'] });
      navigate(`/admin/rekonsiliasi/${id}`);
    },
  });

  const submit = (event: FormEvent) => {
    event.preventDefault();
    start.mutate(date);
  };

  const dateError = start.error instanceof ApiError ? (start.error.fieldErrors.date ?? null) : null;

  return (
    <div className="page">
      <PageHead
        title="Rekonsiliasi"
        description="Mencocokkan top up di buku besar dengan laporan settlement payment gateway. Berjalan otomatis setiap hari pukul 00.30 WIB."
      />

      <div className="stack">
        <section className="card" aria-labelledby="jalankan">
          <div className="card-head">
            <h2 id="jalankan">Jalankan sekarang</h2>
          </div>
          {start.isError && !dateError && <ErrorAlert error={start.error} title="Rekonsiliasi belum berjalan" />}
          <form className="form form-inline" onSubmit={submit} noValidate>
            {/* Tanggal ditampilkan dalam format Indonesia (hh/bb/tttt) apa pun bahasa sistemnya. */}
            <I18nProvider locale="id-ID">
              <DatePicker
                className="field"
                value={parseDate(date)}
                onChange={(value) => value && setDate(value.toString())}
                maxValue={runs.data ? parseDate(runs.data.today) : undefined}
                isInvalid={dateError != null}
                validationBehavior="aria"
              >
                <Label>Tanggal transaksi</Label>
                <Group className="date-group">
                  <DateInput className="date-input">
                    {(segment) => <DateSegment segment={segment} className="date-segment" />}
                  </DateInput>
                  <Button className="date-button" aria-label="Buka kalender">
                    <CalendarDays size={20} strokeWidth={1.9} aria-hidden="true" />
                  </Button>
                </Group>
                <FieldError>{dateError}</FieldError>
                <Popover className="popover" offset={6}>
                  <Dialog className="calendar" aria-label="Kalender">
                    <Calendar>
                      <header>
                        <Button slot="previous" aria-label="Bulan sebelumnya">
                          <ChevronLeft size={20} strokeWidth={1.9} aria-hidden="true" />
                        </Button>
                        <Heading />
                        <Button slot="next" aria-label="Bulan berikutnya">
                          <ChevronRight size={20} strokeWidth={1.9} aria-hidden="true" />
                        </Button>
                      </header>
                      <CalendarGrid>{(day) => <CalendarCell date={day} className="calendar-cell" />}</CalendarGrid>
                    </Calendar>
                  </Dialog>
                </Popover>
              </DatePicker>
            </I18nProvider>
            <button className="btn" type="submit" disabled={start.isPending}>
              {start.isPending ? 'Mencocokkan…' : 'Jalankan rekonsiliasi'}
            </button>
          </form>
        </section>

        <section className="card" aria-labelledby="riwayat-rekon">
          <div className="card-head">
            <h2 id="riwayat-rekon">30 rekonsiliasi terakhir</h2>
          </div>
          {runs.isPending && <Loading />}
          {runs.isError && <ErrorAlert error={runs.error} />}
          {runs.data?.runs.length === 0 && <p className="empty">Belum pernah dijalankan.</p>}
          {runs.data && runs.data.runs.length > 0 && (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th scope="col">Tanggal transaksi</th>
                    <th scope="col">Dijalankan</th>
                    <th scope="col" className="num">
                      Cocok
                    </th>
                    <th scope="col">Hasil</th>
                  </tr>
                </thead>
                <tbody>
                  {runs.data.runs.map((run) => (
                    <tr key={run.id}>
                      <td>
                        <Link to={`/admin/rekonsiliasi/${run.id}`}>{formatBusinessDate(run.business_date)}</Link>
                      </td>
                      <td>
                        {formatDateTime(run.started_at)}
                        <br />
                        <span className="muted">{TRIGGER_LABEL[run.trigger] ?? run.trigger}</span>
                      </td>
                      <td className="num">{run.matched}</td>
                      <td>
                        <RunBadge run={run} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
