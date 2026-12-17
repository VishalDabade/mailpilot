import { Card } from 'antd';
import { useSearchParams } from 'react-router-dom';
import { PageHeader } from '@/shared/ui/PageHeader';
import { RecipientPicker } from './RecipientPicker';
import type { RecipientSelection } from './recipientApi';
import { RecipientSummary } from './RecipientSummary';

/** The selection lives in the address (?list=…&group=…&seg=…&xlist=…&xgroup=…&xseg=…), so it can be linked to. */
const PARAMS: Record<keyof RecipientSelection, string> = {
  lists: 'list',
  groups: 'group',
  excludeLists: 'xlist',
  excludeGroups: 'xgroup',
  segments: 'seg',
  excludeSegments: 'xseg',
};

/** Who would get an email sent to some lists, groups and segments: the count, why others are left out, and who. */
export function RecipientCheckPage() {
  const [params, setParams] = useSearchParams();
  const selection: RecipientSelection = {
    lists: params.getAll(PARAMS.lists),
    groups: params.getAll(PARAMS.groups),
    excludeLists: params.getAll(PARAMS.excludeLists),
    excludeGroups: params.getAll(PARAMS.excludeGroups),
    segments: params.getAll(PARAMS.segments),
    excludeSegments: params.getAll(PARAMS.excludeSegments),
  };
  const change = (next: RecipientSelection) => {
    const out = new URLSearchParams();
    (Object.keys(PARAMS) as (keyof RecipientSelection)[]).forEach((k) =>
      next[k].forEach((id) => out.append(PARAMS[k], id)),
    );
    setParams(out, { replace: true });
  };

  return (
    <>
      <PageHeader
        title="Recipient check"
        subtitle="See who an email to some lists, groups and segments would reach. Each contact counts once; contacts in a list, group or segment you leave out, and contacts who are not subscribed or are suppressed, never receive. Campaigns use the same rules."
        breadcrumb={[{ label: 'Contacts', to: '/contacts' }, { label: 'Recipient check' }]}
      />
      <Card style={{ marginBottom: 16 }}>
        <RecipientPicker value={selection} onChange={change} />
      </Card>
      <RecipientSummary selection={selection} />
    </>
  );
}
