-- Open and click tracking for each campaign (T-02); on unless switched off. delivery-service also has a
-- company-wide switch: an email is tracked only when both are on.
ALTER TABLE campaign ADD COLUMN track_opens boolean NOT NULL DEFAULT true;
ALTER TABLE campaign ADD COLUMN track_clicks boolean NOT NULL DEFAULT true;
