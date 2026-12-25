import { createContext, useContext } from 'react';
import type { AiMode } from './aiSamples';

export interface AiOpen {
  mode?: AiMode;
  /** Text to start from (the topic, or the text to improve). */
  prompt?: string;
  /** Called with a chosen result; without it results can only be copied. */
  onUse?: (text: string) => void;
  /** The label of the use button, e.g. "Use as subject". */
  useLabel?: string;
}

export interface AiAssistantApi {
  open: (options?: AiOpen) => void;
}

export const AiAssistantContext = createContext<AiAssistantApi | null>(null);

/** Opens the AI assistant panel (a UI preview); null outside the app shell. */
export function useAiAssistant(): AiAssistantApi | null {
  return useContext(AiAssistantContext);
}
