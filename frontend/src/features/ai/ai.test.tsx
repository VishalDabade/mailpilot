import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Providers } from '@/app/Providers';
import { AiAssistantProvider } from './AiAssistant';
import { AiButton } from './AiButton';
import { sampleResults } from './aiSamples';
import { useAiAssistant } from './useAiAssistant';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('AI assistant examples', () => {
  it('makes three subject lines and email texts from what was typed, offline', () => {
    const subjects = sampleResults({
      mode: 'subject',
      prompt: 'Winter jackets 20% off',
      tone: 'urgent',
      length: 'medium',
    });
    expect(subjects).toHaveLength(3);
    expect(subjects[0]).toBe('Last chance: winter jackets 20% off');
    const texts = sampleResults({
      mode: 'write',
      prompt: 'Webinar on 12 January',
      tone: 'friendly',
      length: 'short',
    });
    expect(texts).toHaveLength(3);
    expect(texts[0]).toContain('Hi {{first_name | "there"}},');
  });
});

function Subject({ onUse }: { onUse: (text: string) => void }) {
  const ai = useAiAssistant();
  return (
    <button
      type="button"
      onClick={() =>
        ai?.open({ mode: 'subject', prompt: 'Holiday sale', onUse, useLabel: 'Use as subject' })
      }
    >
      Suggest
    </button>
  );
}

describe('the AI assistant panel', () => {
  it('opens from the top bar, says it is a preview and sends nothing', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch');
    render(
      <Providers>
        <AiAssistantProvider>
          <AiButton />
        </AiAssistantProvider>
      </Providers>,
    );
    fireEvent.click(screen.getByRole('button', { name: 'AI assistant' }));
    expect(await screen.findByText('Design preview')).toBeInTheDocument();
    const generate = screen.getByRole('button', { name: /Generate/ });
    expect(generate).toBeDisabled();
    fireEvent.change(screen.getByLabelText('What is the email about?'), {
      target: { value: 'New spring collection' },
    });
    fireEvent.click(generate);
    const results = within(await screen.findByRole('region', { name: 'Results' }));
    expect(await results.findByLabelText('Suggestion 1', {}, { timeout: 3000 })).toHaveTextContent(
      'Good news: new spring collection',
    );
    expect(fetch).not.toHaveBeenCalled();
  });

  it('puts a chosen suggestion where it was asked for', async () => {
    const onUse = vi.fn();
    render(
      <Providers>
        <AiAssistantProvider>
          <Subject onUse={onUse} />
        </AiAssistantProvider>
      </Providers>,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Suggest' }));
    expect(await screen.findByLabelText('What is the email about?')).toHaveValue('Holiday sale');
    fireEvent.click(screen.getByRole('button', { name: /Generate/ }));
    const use = await screen.findAllByRole('button', { name: /Use as subject/ }, { timeout: 3000 });
    fireEvent.click(use[0]!);
    await waitFor(() => expect(onUse).toHaveBeenCalledWith('Good news: holiday sale'));
  });
});
