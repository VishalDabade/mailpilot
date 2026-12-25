import { BulbOutlined } from '@ant-design/icons';
import { Button, Tooltip } from 'antd';
import { useAiAssistant } from './useAiAssistant';

/** The top bar's way into the AI assistant (a UI preview). */
export function AiButton() {
  const ai = useAiAssistant();
  if (!ai) return null;
  return (
    <Tooltip title="AI assistant (preview)">
      <Button
        type="text"
        icon={<BulbOutlined />}
        aria-label="AI assistant"
        onClick={() => ai.open()}
      />
    </Tooltip>
  );
}
