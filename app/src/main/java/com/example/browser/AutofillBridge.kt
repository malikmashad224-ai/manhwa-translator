package com.example.browser

import android.net.Uri
import android.webkit.JavascriptInterface
import java.net.URI

class AutofillBridge(
    private val onCredentialsSubmitted: (domain: String, username: String, password: String) -> Unit
) {
    @JavascriptInterface
    fun onFormSubmit(domain: String, user: String, pass: String) {
        if (pass.isNotBlank() && (user.isNotBlank() || pass.length >= 4)) {
            onCredentialsSubmitted(domain, user.trim(), pass.trim())
        }
    }

    companion object {
        fun extractDomain(url: String?): String {
            if (url.isNullOrBlank()) return ""
            return try {
                val uri = Uri.parse(url)
                val host = uri.host ?: ""
                if (host.startsWith("www.")) host.substring(4) else host
            } catch (_: Exception) {
                ""
            }
        }

        fun getAutofillInjectionJs(username: String, pass: String): String {
            val safeUser = username.replace("\\", "\\\\").replace("\"", "\\\"").replace("'", "\\'")
            val safePass = pass.replace("\\", "\\\\").replace("\"", "\\\"").replace("'", "\\'")

            return """
                (function() {
                    try {
                        var passInputs = document.querySelectorAll('input[type="password"]');
                        if (passInputs.length > 0) {
                            var passInput = passInputs[0];
                            passInput.value = "$safePass";
                            passInput.dispatchEvent(new Event('input', { bubbles: true }));
                            passInput.dispatchEvent(new Event('change', { bubbles: true }));

                            // Find nearest username / email field preceding the password
                            var form = passInput.form;
                            var userInput = null;
                            if (form) {
                                userInput = form.querySelector('input[type="email"], input[type="text"], input[name*="user"], input[name*="email"], input[id*="user"], input[id*="email"]');
                            }
                            if (!userInput) {
                                var allInputs = Array.from(document.querySelectorAll('input[type="text"], input[type="email"], input[type="tel"]'));
                                var passIdx = allInputs.indexOf(passInput);
                                if (passIdx > 0) {
                                    userInput = allInputs[passIdx - 1];
                                } else if (allInputs.length > 0) {
                                    userInput = allInputs[0];
                                }
                            }
                            if (userInput && "$safeUser".length > 0) {
                                userInput.value = "$safeUser";
                                userInput.dispatchEvent(new Event('input', { bubbles: true }));
                                userInput.dispatchEvent(new Event('change', { bubbles: true }));
                            }
                            return true;
                        }
                    } catch (e) {
                        console.error('Autofill error: ', e);
                    }
                    return false;
                })();
            """.trimIndent()
        }

        fun getFormDetectorJs(): String {
            return """
                (function() {
                    if (window.__autofillDetectorInstalled) return;
                    window.__autofillDetectorInstalled = true;

                    function checkAndReportForm(form) {
                        try {
                            var passField = form.querySelector('input[type="password"]');
                            if (!passField || !passField.value) return;

                            var userField = form.querySelector('input[type="email"], input[type="text"], input[name*="user"], input[name*="email"], input[id*="user"], input[id*="email"]');
                            var userVal = userField ? userField.value : '';
                            var passVal = passField.value;
                            var domain = window.location.hostname.replace(/^www\./, '');

                            if (passVal.length >= 2 && window.AndroidAutofill) {
                                window.AndroidAutofill.onFormSubmit(domain, userVal, passVal);
                            }
                        } catch (e) {}
                    }

                    // Intercept form submissions
                    document.addEventListener('submit', function(e) {
                        if (e.target && e.target.tagName === 'FORM') {
                            checkAndReportForm(e.target);
                        }
                    }, true);

                    // Intercept button clicks that may submit without form tag
                    document.addEventListener('click', function(e) {
                        var target = e.target;
                        if (target && (target.type === 'submit' || target.id.indexOf('login') !== -1 || target.className.indexOf('login') !== -1 || target.innerText.toLowerCase().indexOf('log in') !== -1 || target.innerText.toLowerCase().indexOf('sign in') !== -1)) {
                            var form = target.closest('form');
                            if (form) {
                                checkAndReportForm(form);
                            } else {
                                var passField = document.querySelector('input[type="password"]');
                                if (passField && passField.value) {
                                    var userField = document.querySelector('input[type="email"], input[type="text"]');
                                    var domain = window.location.hostname.replace(/^www\./, '');
                                    if (window.AndroidAutofill) {
                                        window.AndroidAutofill.onFormSubmit(domain, userField ? userField.value : '', passField.value);
                                    }
                                }
                            }
                        }
                    }, true);
                })();
            """.trimIndent()
        }
    }
}
