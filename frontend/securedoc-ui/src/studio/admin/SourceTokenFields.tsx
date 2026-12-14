import type { DestinationSettings } from '../../types';
import { TextField, Toggle } from './shared';

/** Task 0309: where a polling source's OAuth 2.0 token comes from (inside the connection editor's "Where and how to connect"). */
export default function SourceTokenFields({ value, onChange }: {
  value: DestinationSettings;
  onChange: (v: DestinationSettings) => void;
}) {
  const set = (change: Partial<DestinationSettings>) => onChange({ ...value, ...change });
  return <>
    <div className="cf-ad-span"><TextField label="Where the token comes from" required mono value={value.tokenAddress || ''} placeholder="https://…"
      onChange={(v) => set({ tokenAddress: v })} hint="Where LexaVault gets its sign-in token before it collects." /></div>
    <TextField label="Client ID" required mono value={value.clientId || ''} onChange={(v) => set({ clientId: v })} />
    <TextField label="Scope" mono value={value.scope || ''} onChange={(v) => set({ scope: v })} hint="Only if the login system asks for one." />
    <TextField label="Audience" mono value={value.audience || ''} onChange={(v) => set({ audience: v })} hint="Only if the login system asks for one." />
    <Toggle label="Give the key to the token address as a basic sign-in" checked={value.clientSecretBasic}
      onChange={(v) => set({ clientSecretBasic: v })} />
  </>;
}
