(function () {
	"use strict";

	// Shared "Learn more" for a failure a screen reports in one short line. The
	// line stays short; the reason opens in a dialog on demand. The reason is the
	// backend's own sentence whenever it gave one - the screen never invents why
	// something was refused - and otherwise what the browser could tell: the
	// session ended, the server answered with an error code, or it could not be
	// reached at all. One dialog per page, built on first use.

	var t = window.NimbusFileManagerI18n.t;
	var dialog, reasonText;

	function ensureDialog() {
		if (dialog) {
			return;
		}

		dialog = document.createElement("dialog");
		dialog.className = "action-dialog error-details-dialog";
		dialog.setAttribute("aria-labelledby", "errorDetailsTitle");

		var header = document.createElement("header");
		header.className = "action-dialog-header";

		var title = document.createElement("h2");
		title.id = "errorDetailsTitle";
		title.textContent = t("js.errorDetails.title");
		header.appendChild(title);

		reasonText = document.createElement("p");
		reasonText.className = "error-details-reason";

		var actions = document.createElement("div");
		actions.className = "actions";

		var close = document.createElement("button");
		close.type = "button";
		close.className = "button";
		close.textContent = t("action.close");
		close.addEventListener("click", function () { dialog.close(); });
		actions.appendChild(close);

		dialog.appendChild(header);
		dialog.appendChild(reasonText);
		dialog.appendChild(actions);
		document.body.appendChild(dialog);
	}

	function failure(reason) {
		var error = new Error(reason);

		error.reason = reason;

		return error;
	}

	function isJson(response) {
		return (response.headers.get("Content-Type") || "").indexOf("json") !== -1;
	}

	/**
	 * Reads a response as JSON, or rejects with the reason it could not be: the
	 * backend's sentence from the error body, or what the response itself shows.
	 * A redirect to an HTML page is the sign-in page - the session ended.
	 */
	function json(response) {
		if (response.ok && isJson(response)) {
			return response.json();
		}

		if (response.ok || response.redirected) {
			return Promise.reject(failure(t("js.errorDetails.session")));
		}

		var fallback = t("js.errorDetails.status", response.status);

		if (!isJson(response)) {
			return Promise.reject(failure(fallback));
		}

		return response.json().then(function (body) {
			throw failure(body && (body.error || body.message) || fallback);
		}, function () {
			throw failure(fallback);
		});
	}

	/**
	 * The reason to show for a failure. One that came from a response carries it;
	 * a fetch that never reached the server fails with a TypeError; anything else
	 * broke in this page, and its own message is the only honest account of it.
	 */
	function reasonFor(error) {
		if (error && error.reason) {
			return error.reason;
		}

		if (!error || (error instanceof TypeError && /fetch|network/i.test(error.message))) {
			return t("js.errorDetails.network");
		}

		return String(error.message || error);
	}

	/** Adds a "Learn more" button after the short line in {@code container}. */
	function attach(container, error) {
		var reason = reasonFor(error);

		var button = document.createElement("button");
		button.type = "button";
		button.className = "button secondary error-details-more";
		button.textContent = t("js.errorDetails.more");
		button.addEventListener("click", function (event) {
			event.preventDefault();
			event.stopPropagation();
			ensureDialog();
			reasonText.textContent = reason;
			dialog.showModal();
		});

		container.appendChild(document.createTextNode(" "));
		container.appendChild(button);
	}

	window.NimbusErrorDetails = { json: json, attach: attach };
})();