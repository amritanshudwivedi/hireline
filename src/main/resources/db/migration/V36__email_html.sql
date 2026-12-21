-- The HTML part of an email, made from the same template as its plain text when it is queued (EmailHtml).
-- NULL on emails queued before HTML emails: they go as plain text only.
ALTER TABLE email_message ADD COLUMN html text;
