import { Card, Checkbox, Flex, Select, Table, Tag, Tooltip, Typography } from 'antd';
import { useMemo } from 'react';
import type { MailPilotUser } from '@/shared/auth/session';
import { humanize, moduleLabel } from '@/shared/ui/format';
import { groupCatalog, mayGive, type Area, type Grants } from './accessRules';
import type { Permission, Scope } from './api';

interface Props {
  permissions: Permission[];
  value: Grants;
  /** Leave out for a read-only grid. */
  onChange?: (next: Grants) => void;
  /** Grants the role had when the editor opened: keeping them needs no permission of one's own. */
  initial?: Grants;
  user?: MailPilotUser | null;
}

/** The module × action grid of a role's permissions, with ALL/OWN where a permission allows it. */
export function PermissionMatrix({
  permissions,
  value,
  onChange,
  initial = {},
  user = null,
}: Props) {
  const groups = useMemo(() => groupCatalog(permissions), [permissions]);
  const editable = !!onChange;

  /** Why a box cannot be ticked or changed, if it cannot. */
  const blocked = (p: Permission, scope: Scope): string | undefined => {
    if (!editable) return undefined;
    if (initial[p.code] === scope) return undefined;
    return mayGive(user, p.code, scope)
      ? undefined
      : 'You can only give permissions you have yourself.';
  };

  const set = (code: string, scope: Scope | null) => {
    if (!onChange) return;
    const next = { ...value };
    if (scope) next[code] = scope;
    else delete next[code];
    onChange(next);
  };

  return (
    <Flex vertical gap={16}>
      {groups.map((g) => {
        const granted = g.permissions.filter((p) => value[p.code]).length;
        const givable = g.permissions.filter((p) => !blocked(p, 'ALL'));
        const allTicked = givable.length > 0 && givable.every((p) => value[p.code]);
        return (
          <Card
            key={g.module}
            size="small"
            title={moduleLabel(g.module.toUpperCase())}
            extra={
              <Flex gap={12} align="center">
                <Typography.Text type="secondary">
                  {granted} of {g.permissions.length}
                </Typography.Text>
                {editable && givable.length > 0 && (
                  <Checkbox
                    checked={allTicked}
                    indeterminate={!allTicked && granted > 0}
                    onChange={(e) => {
                      const next = { ...value };
                      for (const p of givable) {
                        if (e.target.checked) next[p.code] = next[p.code] ?? 'ALL';
                        else delete next[p.code];
                      }
                      onChange?.(next);
                    }}
                  >
                    All of {moduleLabel(g.module.toUpperCase())}
                  </Checkbox>
                )}
              </Flex>
            }
          >
            <Table<Area>
              rowKey="submodule"
              size="small"
              pagination={false}
              scroll={{ x: 'max-content' }}
              dataSource={g.areas}
              columns={[
                {
                  title: 'Area',
                  key: 'area',
                  fixed: 'left',
                  render: (_, a) => humanize(a.submodule),
                },
                ...g.actions.map((action) => ({
                  title: humanize(action),
                  key: action,
                  align: 'center' as const,
                  render: (_: unknown, a: Area) => {
                    const p = a.byAction[action];
                    if (!p) {
                      return (
                        <Typography.Text type="secondary" aria-hidden>
                          —
                        </Typography.Text>
                      );
                    }
                    const scope = value[p.code];
                    const reason = blocked(p, scope ?? 'ALL');
                    const off = p.status === 'INACTIVE';
                    return (
                      <Flex vertical align="center" gap={4}>
                        <Tooltip
                          title={
                            <>
                              <strong>{p.name}</strong>
                              <br />
                              {p.description}
                              {off && (
                                <>
                                  <br />
                                  Switched off for everyone at the moment.
                                </>
                              )}
                              {!scope && reason && (
                                <>
                                  <br />
                                  {reason}
                                </>
                              )}
                            </>
                          }
                        >
                          <Checkbox
                            aria-label={p.name}
                            checked={!!scope}
                            disabled={!editable || (!scope && !!reason)}
                            onChange={(e) => set(p.code, e.target.checked ? 'ALL' : null)}
                          />
                        </Tooltip>
                        {off && <Tag style={{ marginInlineEnd: 0 }}>Off</Tag>}
                        {scope && p.ownScope && (
                          <Select<Scope>
                            size="small"
                            aria-label={`Records for ${p.name}`}
                            value={scope}
                            disabled={!editable}
                            onChange={(s) => set(p.code, s)}
                            options={[
                              {
                                value: 'ALL',
                                label: 'All records',
                                disabled: !!blocked(p, 'ALL'),
                              },
                              { value: 'OWN', label: 'Own records' },
                            ]}
                            style={{ width: 128 }}
                          />
                        )}
                      </Flex>
                    );
                  },
                })),
              ]}
            />
          </Card>
        );
      })}
    </Flex>
  );
}
