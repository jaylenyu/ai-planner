import type { ReactNode } from 'react';
import { cn } from '@/lib/utils';
import { Table, TableContainer, Td, Th } from '@/components/ui/table';

export type AdminColumn<T> = {
  header: string;
  cell: (row: T) => ReactNode;
  align?: 'left' | 'right';
  className?: string;
};

/** 읽기 전용 표. ui/table 을 감싸 가로 스크롤은 컨테이너 안에서만 일어나게 한다. */
export function AdminTable<T>({
  rows,
  columns,
  rowKey,
  empty = '표시할 데이터가 없습니다.',
}: {
  rows: T[];
  columns: AdminColumn<T>[];
  rowKey: (row: T, index: number) => string;
  empty?: string;
}) {
  return (
    <TableContainer>
      <Table className="min-w-120">
        <thead>
          <tr>
            {columns.map((c) => (
              <Th key={c.header} align={c.align}>
                {c.header}
              </Th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.length ? (
            rows.map((row, i) => (
              <tr key={rowKey(row, i)} className="hover:bg-surface-2">
                {columns.map((c) => (
                  <Td key={c.header} align={c.align} className={cn(c.align === 'right' && 'whitespace-nowrap', c.className)}>
                    {c.cell(row)}
                  </Td>
                ))}
              </tr>
            ))
          ) : (
            <tr>
              <td colSpan={columns.length} className="px-3 py-8 text-center text-cell text-fg-muted">
                {empty}
              </td>
            </tr>
          )}
        </tbody>
      </Table>
    </TableContainer>
  );
}
