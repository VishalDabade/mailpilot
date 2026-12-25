import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { hasChoice } from '@/features/audience/recipientApi';
import { ApiError } from '@/shared/api/client';
import { useAuth } from '@/shared/auth/useAuth';
import { useToast } from '@/shared/ui/toast';
import { campaignsApi, defaultCampaignName, type Campaign } from './campaignApi';

/** A draft nothing was chosen for yet: no recipients, sender, subject or email, and not renamed. */
export function isEmptyDraft(c: Campaign): boolean {
  return (
    c.status === 'DRAFT' &&
    !c.archived &&
    c.done === 0 &&
    !hasChoice(c.recipients) &&
    !c.senderId &&
    !c.subject &&
    !c.contentId &&
    !c.description &&
    c.name.startsWith('Email campaign · ')
  );
}

/**
 * "Create campaign": opens the caller's own untouched empty draft when there is one (so pressing it
 * again, going back or reloading never piles up empty drafts), else starts a draft with a dated name.
 */
export function useCreateCampaign() {
  const navigate = useNavigate();
  const toast = useToast();
  const { user } = useAuth();
  const [busy, setBusy] = useState(false);
  const create = async (options: { replace?: boolean } = {}) => {
    setBusy(true);
    try {
      let empty: Campaign | undefined;
      try {
        const drafts = await campaignsApi.list({
          page: 0,
          size: 20,
          sort: 'createdAt,desc',
          status: 'DRAFT',
          mine: true,
        });
        empty = drafts.data.find((c) => isEmptyDraft(c) && (!user || c.ownerId === user.id));
      } catch {
        // looking for an empty draft is a convenience only: a new one is started
      }
      if (empty) {
        toast.success('Your empty draft was opened, so no second one is made.');
        navigate(`/campaigns/${empty.id}`, { replace: options.replace });
        return;
      }
      const r = await campaignsApi.create(defaultCampaignName());
      navigate(`/campaigns/${r.data.id}`, { replace: options.replace });
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The campaign could not be started.');
      setBusy(false);
    }
  };
  return { create, busy };
}
