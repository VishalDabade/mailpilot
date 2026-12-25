/** Lists, groups and segments side by side, each with an example: shown on their pages until closed. */
import { FilterOutlined, TeamOutlined, UnorderedListOutlined } from '@ant-design/icons';
import { Alert, Col, Row, Typography } from 'antd';
import { useState, type ReactNode } from 'react';

const HIDDEN_KEY = 'mailpilot.audience.kindsHelpHidden';

function Kind({
  icon,
  name,
  what,
  example,
  current,
}: {
  icon: ReactNode;
  name: string;
  what: string;
  example: string;
  current: boolean;
}) {
  return (
    <Col xs={24} md={8}>
      <Typography.Text strong={current}>
        {icon} {name}
        {current && ' (this page)'}
      </Typography.Text>
      <Typography.Paragraph type="secondary" style={{ margin: '4px 0 0', fontSize: 13 }}>
        {what}
        <br />
        <Typography.Text italic style={{ fontSize: 13 }}>
          Example: {example}
        </Typography.Text>
      </Typography.Paragraph>
    </Col>
  );
}

export function AudienceKinds({ current }: { current: 'list' | 'group' | 'segment' }) {
  const [hidden, setHidden] = useState(() => {
    try {
      return localStorage.getItem(HIDDEN_KEY) === '1';
    } catch {
      return false;
    }
  });
  if (hidden) return null;
  return (
    <Alert
      type="info"
      closable={{ 'aria-label': 'Close the explanation of lists, groups and segments' }}
      onClose={() => {
        setHidden(true);
        try {
          localStorage.setItem(HIDDEN_KEY, '1');
        } catch {
          // remembered only as a convenience
        }
      }}
      style={{ marginBottom: 16 }}
      title="Lists, groups and segments: which to use?"
      description={
        <Row gutter={[24, 12]} style={{ marginTop: 8 }}>
          <Kind
            icon={<UnorderedListOutlined />}
            name="List"
            what="Contacts you put together yourself, by hand or from an import file. They stay until you take them off."
            example="“Webinar 12 Dec attendees”, imported from the registration sheet."
            current={current === 'list'}
          />
          <Kind
            icon={<TeamOutlined />}
            name="Group"
            what="A lasting way to organise contacts, with a category, colour and status (set it inactive to pause it)."
            example="“VIP customers” (category Customer type, gold), or “Pune office”."
            current={current === 'group'}
          />
          <Kind
            icon={<FilterOutlined />}
            name="Segment"
            what="Contacts picked by rules. A dynamic segment updates itself as contacts change; nobody is added by hand."
            example="“Opened an email in the last 30 days and city is Pune”."
            current={current === 'segment'}
          />
        </Row>
      }
    />
  );
}
