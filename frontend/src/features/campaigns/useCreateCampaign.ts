import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '@/shared/api/client';
import { useToast } from '@/shared/ui/toast';
import { campaignsApi, defaultCampaignName } from './campaignApi';

/** "Create campaign": starts a draft with a dated name and opens it. */
export function useCreateCampaign() {
  const navigate = useNavigate();
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const create = async () => {
    setBusy(true);
    try {
      const r = await campaignsApi.create(defaultCampaignName());
      navigate(`/campaigns/${r.data.id}`);
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : 'The campaign could not be started.');
      setBusy(false);
    }
  };
  return { create, busy };
}
