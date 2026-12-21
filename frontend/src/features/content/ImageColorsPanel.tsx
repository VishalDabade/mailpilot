import { BgColorsOutlined } from '@ant-design/icons';
import { Button, Dropdown, Flex, Tooltip, Typography, theme } from 'antd';
import { useState } from 'react';
import { copyText } from '@/shared/copyText';
import { useToast } from '@/shared/ui/toast';
import { colorTargets, eyeDropper, mergeColors } from './imageColors';

/**
 * "Colors from your images": the main colors of the images in the email as swatches, plus colors
 * picked with the eyedropper. Clicking a swatch offers what it can color on the selected part.
 */
export function ImageColorsPanel({
  colors,
  selectedType,
  onApply,
}: {
  colors: string[];
  /** The MJML type of the selected part, or null. */
  selectedType: string | null;
  onApply: (attribute: string, hex: string) => void;
}) {
  const { token } = theme.useToken();
  const toast = useToast();
  const [picked, setPicked] = useState<string[]>([]);
  const dropper = typeof window !== 'undefined' && 'EyeDropper' in window;
  const targets = colorTargets(selectedType);
  const swatches = mergeColors([picked, colors], 12);

  const pick = async () => {
    const d = eyeDropper();
    if (!d) return;
    try {
      const { sRGBHex } = await d.open();
      const hex = sRGBHex.toLowerCase();
      setPicked((p) => [hex, ...p.filter((x) => x !== hex)].slice(0, 4));
      toast.success(`Picked ${hex}. Click the swatch to use it.`);
    } catch {
      // closed with Escape: nothing picked
    }
  };

  const copy = (hex: string) => {
    void copyText(hex)
      .then(() => toast.success(`${hex} copied.`))
      .catch(() => toast.error('Could not copy the color.'));
  };

  return (
    <section aria-label="Colors from your images" style={{ marginBottom: 12 }}>
      <Flex align="center" justify="space-between" style={{ marginBottom: 6 }}>
        <Typography.Text strong style={{ fontSize: 13 }}>
          Colors from your images
        </Typography.Text>
        {dropper && (
          <Tooltip title="Pick a color from anywhere on the screen">
            <Button
              size="small"
              type="text"
              icon={<BgColorsOutlined />}
              aria-label="Pick a color"
              onClick={() => void pick()}
            />
          </Tooltip>
        )}
      </Flex>
      {swatches.length === 0 ? (
        <Typography.Paragraph type="secondary" style={{ fontSize: 12, margin: 0 }}>
          Add an image, such as your logo, and its colors show here.
        </Typography.Paragraph>
      ) : (
        <>
          <Flex wrap gap={6} role="list" aria-label="Colors">
            {swatches.map((hex) => (
              <span key={hex} role="listitem">
                <Dropdown
                  trigger={['click']}
                  menu={{
                    items: [
                      ...targets.map((t) => ({
                        key: t.attribute,
                        label: `Use as ${t.label.toLowerCase()}`,
                        onClick: () => onApply(t.attribute, hex),
                      })),
                      ...(targets.length ? [{ type: 'divider' as const }] : []),
                      { key: 'copy', label: `Copy ${hex}`, onClick: () => copy(hex) },
                    ],
                  }}
                >
                  <button
                    type="button"
                    className="mp-focus"
                    aria-label={`Color ${hex}`}
                    title={hex}
                    style={{
                      all: 'unset',
                      cursor: 'pointer',
                      width: 26,
                      height: 26,
                      borderRadius: token.borderRadiusSM,
                      background: hex,
                      boxShadow: `inset 0 0 0 1px ${token.colorBorder}`,
                    }}
                  />
                </Dropdown>
              </span>
            ))}
          </Flex>
          <Typography.Paragraph type="secondary" style={{ fontSize: 12, margin: '6px 0 0' }}>
            {targets.length
              ? 'Click a color to use it on what is selected.'
              : 'Select a row, text or button, then click a color to use it.'}
          </Typography.Paragraph>
        </>
      )}
    </section>
  );
}
