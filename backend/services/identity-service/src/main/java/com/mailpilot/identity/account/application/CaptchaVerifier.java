package com.mailpilot.identity.account.application;

/**
 * Bot check on public forms (plan 3.1: sign-up). The provider (hCaptcha, reCAPTCHA or Turnstile) is an
 * open choice in the plan's integration list; until it is made, {@code none} accepts every request and
 * logs a warning at start-up.
 */
public interface CaptchaVerifier {

    /** Field name the page posts the widget's response in. */
    String RESPONSE_FIELD = "captchaResponse";

    boolean verify(String response, String remoteAddress);

    /** Whether pages should render a widget. */
    boolean enabled();
}
