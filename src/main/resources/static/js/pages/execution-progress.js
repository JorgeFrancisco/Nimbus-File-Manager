(function () {
	var executionStatus = window.NimbusFileManagerExecutionStatus;
	var t = window.NimbusFileManagerI18n.t;

	// Holds a "resume poll()" callback while the tab is hidden, instead of relying on the
	// browser's own background-tab timer throttling (which is inconsistent across browsers and
	// can still leak a request every minute or two). A forgotten/backgrounded tab therefore sends
	// zero requests until the user actually looks at it again.
	var resumeOnVisible = null;

	document.addEventListener("visibilitychange", function () {
		if (!document.hidden && resumeOnVisible) {
			var resume = resumeOnVisible;

			resumeOnVisible = null;
			resume();
		}
	});

	function render(data, resultUrl) {
		document.getElementById("statusValue").textContent = data.statusLabel;
		document.getElementById("foundValue").textContent = data.filesFound;
		document.getElementById("totalValue").textContent = data.totalExpected != null ? data.totalExpected : "-";
		document.getElementById("errorsValue").textContent = data.errors;

		// The cards are drawn only for the runs that move files, with the labels the
		// server chose; which counter means "moved so far" is the server's call too.
		var movedValue = document.getElementById("movedValue");
		var skippedValue = document.getElementById("skippedValue");

		if (movedValue) {
			movedValue.textContent = data.movedSoFar != null ? data.movedSoFar : 0;
		}

		if (skippedValue) {
			skippedValue.textContent = data.cacheHits != null ? data.cacheHits : 0;
		}

		var percent = data.percentComplete != null ? data.percentComplete : 0;

		document.getElementById("progressFill").style.width = percent + "%";
		var estimate = executionStatus.eta(data.eta);
		var message = data.message;
		document.getElementById("progressText").textContent = data.percentComplete != null
				? executionStatus.percent(percent) + " - " + (message || "")
				: (message || t("js.execution.processing"));
		if (estimate) document.getElementById("progressText").textContent += " · " + estimate;

		if (!data.finished) {
			if (data.progressTitle) {
				document.getElementById("progressTitle").textContent = data.progressTitle;
			}

			return false;
		}

		document.getElementById("progressTitle").textContent = t("js.execution.completed");
		document.getElementById("progressFill").style.width = "100%";
		document.getElementById("viewResultLink").href = resultUrl;
		document.getElementById("progressActions").style.display = "block";

		var cancelActions = document.getElementById("cancelActions");

		if (cancelActions) {
			cancelActions.style.display = "none";
		}

		return true;
	}

	function renderError(message) {
		document.getElementById("progressTitle").textContent = t("js.execution.status.error");
		document.getElementById("progressText").textContent = message || t("js.execution.loadError");

		var cancelActions = document.getElementById("cancelActions");

		if (cancelActions) {
			cancelActions.style.display = "none";
		}
	}

	function poll(executionId, resultUrl) {
		if (document.hidden) {
			resumeOnVisible = function () { poll(executionId, resultUrl); };

			return;
		}

		fetch("/api/executions/" + executionId)
				.then(function (response) {
					// A non-OK response (eg. 400 "Execution not found") is still valid JSON, so it
					// must be checked here - otherwise it would fall through to render() as if it
					// were progress data, never match a finished status, and poll forever.
					if (!response.ok) {
						return response.json()
								.catch(function () { return {}; })
								.then(function (body) {
									throw new Error(body && body.error ? body.error : "HTTP " + response.status);
								});
					}

					return response.json();
				})
				.then(function (data) {
					var finished = render(data, resultUrl);

					if (!finished) {
						setTimeout(function () { poll(executionId, resultUrl); }, 1500);
					}
				})
				.catch(function (error) {
					if (error instanceof TypeError) {
						// Network-level failure (offline, server restarting, etc.) - keep retrying.
						setTimeout(function () { poll(executionId, resultUrl); }, 3000);
						return;
					}

					// The server responded but the execution is invalid/gone - stop polling.
					renderError(error.message);
				});
	}

	/**
	 * "Cancelar" asks the background thread to stop at its next checkpoint (next file / next
	 * item) - it isn't instantaneous, so the button just disables itself and leaves the regular
	 * poll() loop to pick up the CANCELLED status once the thread actually unwinds.
	 */
	function bindCancel(executionId) {
		var button = document.getElementById("cancelButton");
		var status = document.getElementById("cancelStatus");
		var token = document.getElementById("progressCsrfToken");

		if (!button) {
			return;
		}

		button.addEventListener("click", function () {
			if (!window.confirm(t("js.execution.cancelConfirm"))) {
				return;
			}

			button.disabled = true;
			button.textContent = t("js.execution.cancelling");

			fetch("/app/progress/" + executionId + "/cancel", {
				method: "POST",
				headers: { "X-CSRF-TOKEN": token ? token.value : "" }
			}).then(function (response) {
				return response.json();
			}).then(function (data) {
				if (data.requested) {
					if (status) {
						status.textContent = t("js.execution.cancelRequested");
					}
				} else {
					button.disabled = false;
					button.textContent = t("action.cancel");

					if (status) {
						status.textContent = t("js.execution.cancelFinished");
					}
				}
			}).catch(function () {
				button.disabled = false;
			button.textContent = t("action.cancel");

				if (status) {
					status.textContent = t("js.execution.cancelFailed");
				}
			});
		});
	}

	document.addEventListener("DOMContentLoaded", function () {
		var root = document.getElementById("progressRoot");

		if (!root) {
			return;
		}

		bindCancel(root.dataset.executionId);
		poll(root.dataset.executionId, root.dataset.resultUrl);
	});
})();