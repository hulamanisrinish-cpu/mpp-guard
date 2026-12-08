/**
 * MPP Guard dashboard.
 *
 * Plain ES modules, no build step and no framework: the console is a thin client
 * over the public API. Every number it shows is returned by a SQL aggregate on
 * the server, never computed from a downloaded table.
 */

const API = "/api/v1";

const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));

const state = {
  view: "overview",
  page: 0,
  size: 20,
  filters: {},
  scenarios: [],
  drawerOperationId: null,
  pollTimer: null,
};

const VIEW_META = {
  overview: ["Overview", "Payment reliability at a glance, from persisted data."],
  operations: ["Operations", "Search, filter and inspect every payment operation."],
  analytics: ["Reliability analytics", "Distribution, failures, retries, trends and provider latency."],
  simulation: ["Failure simulation", "Inject provider faults safely. No real money moves."],
  health: ["System health", "Application, database, workers and metrics."],
};

/* ------------------------------------------------------------------ */
/* DOM helpers                                                         */
/* ------------------------------------------------------------------ */

function h(tag, attrs = {}, ...children) {
  const element = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (value === null || value === undefined) continue;
    if (key === "class") element.className = value;
    else if (key === "dataset") Object.assign(element.dataset, value);
    else if (key.startsWith("on") && typeof value === "function") {
      element.addEventListener(key.slice(2).toLowerCase(), value);
    } else element.setAttribute(key, value);
  }
  for (const child of children.flat(Infinity)) {
    if (child === null || child === undefined || child === false) continue;
    element.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return element;
}

function clear(node) {
  while (node.firstChild) node.removeChild(node.firstChild);
}

function badge(status) {
  return h("span", { class: "badge", dataset: { status } }, status || "UNKNOWN");
}

function skeleton(container, rows = 3) {
  clear(container);
  for (let i = 0; i < rows; i++) container.append(h("div", { class: "skeleton-row" }));
}

function showError(error) {
  const banner = $("#banner");
  banner.textContent = error && error.message ? error.message : "The request failed.";
  banner.hidden = false;
}

function clearError() {
  $("#banner").hidden = true;
}

/* ------------------------------------------------------------------ */
/* API                                                                 */
/* ------------------------------------------------------------------ */

async function apiGet(path) {
  const response = await fetch(path, { headers: { Accept: "application/json" } });
  if (!response.ok) throw await apiError(response);
  return response.json();
}

async function apiPost(path, body, headers = {}) {
  const response = await fetch(path, {
    method: "POST",
    headers: { Accept: "application/json", "Content-Type": "application/json", ...headers },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) throw await apiError(response);
  return response.json();
}

async function apiError(response) {
  let body = null;
  try {
    body = await response.json();
  } catch {
    /* non-JSON error */
  }
  const message = body && body.message ? body.message : `${response.status} ${response.statusText}`;
  return { message, code: body && body.code, status: response.status };
}

/* ------------------------------------------------------------------ */
/* Formatting                                                          */
/* ------------------------------------------------------------------ */

const numberFormat = new Intl.NumberFormat(undefined);
const percentFormat = new Intl.NumberFormat(undefined, {
  style: "percent",
  maximumFractionDigits: 1,
});

function fmtInt(value) {
  return numberFormat.format(Number(value || 0));
}

function fmtPercent(value) {
  return percentFormat.format(Number(value || 0));
}

function fmtAmount(amount, currency) {
  const numeric = Number(amount || 0) / 100;
  try {
    return numeric.toLocaleString(undefined, { style: "currency", currency: currency || "USD" });
  } catch {
    return `${numeric.toFixed(2)} ${currency || ""}`;
  }
}

function fmtTime(iso) {
  if (!iso) return "—";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "—";
  return date.toLocaleString(undefined, {
    year: "numeric",
    month: "short",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  });
}

function shortId(id) {
  return id ? String(id).slice(0, 8) : "—";
}

function copyButton(text) {
  return h(
    "button",
    {
      class: "link-btn",
      type: "button",
      title: "Copy",
      onclick: () => navigator.clipboard && navigator.clipboard.writeText(text),
    },
    "copy"
  );
}

/* ------------------------------------------------------------------ */
/* Stat cards                                                          */
/* ------------------------------------------------------------------ */

function statCard(label, value, note, tone) {
  return h(
    "div",
    { class: `stat-card${tone ? ` ${tone}` : ""}` },
    h("span", { class: "stat-label" }, label),
    h("span", { class: "stat-value" }, value),
    note ? h("span", { class: "stat-note" }, note) : null
  );
}

/* ------------------------------------------------------------------ */
/* Overview                                                            */
/* ------------------------------------------------------------------ */

async function loadOverview() {
  const stats = $("#overview-stats");
  stats.setAttribute("aria-busy", "true");
  skeleton(stats, 1);
  skeleton($("#recent-table"), 3);

  const [overview, recent] = await Promise.all([
    apiGet(`${API}/dashboard/overview`),
    apiGet(`${API}/payment-operations?size=8`),
  ]);

  clear(stats);
  stats.append(
    statCard(
      "Total operations",
      fmtInt(overview.totalOperations),
      `${fmtInt(overview.totalAttempts)} provider attempts`
    ),
    statCard(
      "Success rate",
      fmtPercent(overview.successRate),
      `${fmtInt(overview.succeeded)} succeeded`,
      "ok"
    ),
    statCard(
      "Resolved success",
      fmtPercent(overview.resolvedSuccessRate),
      "succeeded ÷ resolved",
      "info"
    ),
    statCard(
      "Failed",
      fmtInt(overview.failed),
      `${fmtPercent(overview.failureRate)} of all operations`,
      "bad"
    ),
    statCard(
      "Awaiting outcome",
      fmtInt(overview.unknown + overview.requiresReconciliation),
      `${fmtInt(overview.unknown)} unknown · ${fmtInt(overview.requiresReconciliation)} needs a human`,
      "unknown"
    ),
    statCard(
      "Retry activity",
      fmtInt(overview.retriedOperations),
      `${fmtInt(overview.retryScheduled)} waiting to retry`,
      "warn"
    )
  );
  stats.setAttribute("aria-busy", "false");

  renderOperationTable($("#recent-table"), recent.content, { compact: true });
}

/* ------------------------------------------------------------------ */
/* Operations                                                          */
/* ------------------------------------------------------------------ */

async function loadOperations() {
  const container = $("#operations-table");
  skeleton(container, 4);

  const params = new URLSearchParams({ page: String(state.page), size: String(state.size) });
  for (const [key, value] of Object.entries(state.filters)) {
    if (value) params.set(key, value);
  }

  const data = await apiGet(`${API}/payment-operations?${params.toString()}`);
  renderOperationTable(container, data.content, { compact: false });

  $("#operations-count").textContent =
    data.totalElements === 0
      ? "No operations"
      : `${fmtInt(data.totalElements)} operation${data.totalElements === 1 ? "" : "s"}`;
  $("#page-label").textContent =
    data.totalPages === 0 ? "Page 0 of 0" : `Page ${data.page + 1} of ${data.totalPages}`;
  $("#prev-page").disabled = data.first;
  $("#next-page").disabled = data.last;
}

function renderOperationTable(container, operations, { compact }) {
  clear(container);

  if (!operations || operations.length === 0) {
    container.append(
      h(
        "div",
        { class: "empty" },
        "No operations yet. Open Failure simulation to create one, or send a request to POST /api/v1/payment-operations."
      )
    );
    return;
  }

  const head = compact
    ? ["Reference", "Status", "Amount", "Attempts", "Updated"]
    : ["Reference", "Status", "Protocol", "Amount", "Attempts", "Provider reference", "Created"];

  const table = h(
    "table",
    {},
    h("thead", {}, h("tr", {}, head.map((title) => h("th", { scope: "col" }, title)))),
    h(
      "tbody",
      {},
      operations.map((operation) => {
        const cells = compact
          ? [
              h("td", {}, h("span", { class: "mono" }, operation.reference)),
              h("td", {}, badge(operation.status)),
              h("td", {}, fmtAmount(operation.amount, operation.currency)),
              h("td", {}, String(operation.retryCount || 0)),
              h("td", { class: "muted-cell" }, fmtTime(operation.updatedAt)),
            ]
          : [
              h("td", {}, h("span", { class: "mono" }, operation.reference)),
              h("td", {}, badge(operation.status)),
              h("td", { class: "mono" }, operation.protocol),
              h("td", {}, fmtAmount(operation.amount, operation.currency)),
              h("td", {}, String(operation.retryCount || 0)),
              h("td", { class: "mono muted-cell" }, operation.providerReference || "—"),
              h("td", { class: "muted-cell" }, fmtTime(operation.createdAt)),
            ];

        return h(
          "tr",
          {
            class: "clickable",
            tabindex: "0",
            role: "button",
            "aria-label": `Open operation ${operation.reference}`,
            onclick: () => openDrawer(operation.id),
            onkeydown: (event) => {
              if (event.key === "Enter" || event.key === " ") {
                event.preventDefault();
                openDrawer(operation.id);
              }
            },
          },
          cells
        );
      })
    )
  );

  container.append(table);
}

/* ------------------------------------------------------------------ */
/* Analytics                                                           */
/* ------------------------------------------------------------------ */

function renderBars(container, entries, toneFor) {
  clear(container);
  const total = entries.reduce((sum, entry) => sum + entry.count, 0);

  if (!entries.length || total === 0) {
    container.append(h("div", { class: "empty" }, "No data yet."));
    return;
  }

  const max = Math.max(...entries.map((entry) => entry.count));
  for (const entry of entries) {
    const width = max === 0 ? 0 : Math.max(2, Math.round((entry.count / max) * 100));
    container.append(
      h(
        "div",
        { class: "bar-row" },
        h("span", { title: entry.label }, entry.label),
        h(
          "div",
          { class: "bar-track", role: "img", "aria-label": `${entry.label}: ${entry.count}` },
          h("div", { class: `bar-fill${toneFor ? ` ${toneFor(entry)}` : ""}`, style: `width:${width}%` })
        ),
        h("span", { class: "bar-count" }, fmtInt(entry.count))
      )
    );
  }
}

function statusTone(status) {
  return {
    SUCCEEDED: "ok",
    FAILED: "bad",
    UNKNOWN: "unknown",
    REQUIRES_RECONCILIATION: "warn",
    RETRY_SCHEDULED: "warn",
    PROCESSING: "info",
  }[status] || "";
}

async function loadAnalytics() {
  const analytics = await apiGet(`${API}/dashboard/analytics?days=14`);

  renderBars(
    $("#status-bars"),
    Object.entries(analytics.statusDistribution || {}).map(([label, count]) => ({ label, count })),
    (entry) => statusTone(entry.label)
  );

  renderBars(
    $("#category-bars"),
    (analytics.failureCategories || []).map((entry) => ({
      label: entry.category,
      count: entry.count,
    })),
    (entry) => (entry.label === "NONE" ? "ok" : "bad")
  );

  renderBars(
    $("#retry-bars"),
    (analytics.retryDistribution || []).map((entry) => ({
      label: entry.attempts <= 1 ? "1 attempt" : `${entry.attempts} attempts`,
      count: entry.count,
    })),
    (entry) => (entry.label === "1 attempt" ? "ok" : "warn")
  );

  renderBars(
    $("#outcome-bars"),
    Object.entries(analytics.providerOutcomes || {}).map(([label, count]) => ({ label, count })),
    (entry) => (entry.label === "APPROVED" ? "ok" : entry.label === "UNCERTAIN" ? "unknown" : "bad")
  );

  renderTrend($("#trend"), analytics.trends || []);

  const latency = analytics.latency || {};
  const latencyStats = $("#latency-stats");
  clear(latencyStats);
  latencyStats.append(
    statCard("Samples", fmtInt(latency.samples), "recorded attempts"),
    statCard("Average", `${Number(latency.averageMs || 0).toFixed(1)} ms`, ""),
    statCard("p50", `${Number(latency.p50Ms || 0).toFixed(1)} ms`, ""),
    statCard("p95", `${Number(latency.p95Ms || 0).toFixed(1)} ms`, ""),
    statCard("p99", `${Number(latency.p99Ms || 0).toFixed(1)} ms`, "")
  );
}

function renderTrend(container, points) {
  clear(container);
  if (!points.length) {
    container.append(h("div", { class: "empty" }, "No trend data yet."));
    return;
  }

  const width = 800;
  const height = 190;
  const padding = { top: 12, right: 12, bottom: 26, left: 30 };
  const plotWidth = width - padding.left - padding.right;
  const plotHeight = height - padding.top - padding.bottom;
  const max = Math.max(1, ...points.map((point) => point.total));
  const step = points.length > 1 ? plotWidth / (points.length - 1) : 0;

  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", `0 0 ${width} ${height}`);
  svg.setAttribute("role", "img");
  svg.setAttribute("aria-label", "Daily operation outcomes");

  const line = (selector, colour) => {
    const path = points
      .map((point, index) => {
        const x = padding.left + index * step;
        const y = padding.top + plotHeight - (selector(point) / max) * plotHeight;
        return `${index === 0 ? "M" : "L"}${x.toFixed(1)},${y.toFixed(1)}`;
      })
      .join(" ");
    const element = document.createElementNS("http://www.w3.org/2000/svg", "path");
    element.setAttribute("d", path);
    element.setAttribute("fill", "none");
    element.setAttribute("stroke", colour);
    element.setAttribute("stroke-width", "2");
    element.setAttribute("stroke-linejoin", "round");
    svg.append(element);
  };

  for (let i = 0; i <= 3; i++) {
    const y = padding.top + (plotHeight / 3) * i;
    const grid = document.createElementNS("http://www.w3.org/2000/svg", "line");
    grid.setAttribute("x1", String(padding.left));
    grid.setAttribute("x2", String(width - padding.right));
    grid.setAttribute("y1", y.toFixed(1));
    grid.setAttribute("y2", y.toFixed(1));
    grid.setAttribute("class", "trend-grid-line");
    svg.append(grid);

    const label = document.createElementNS("http://www.w3.org/2000/svg", "text");
    label.setAttribute("x", "4");
    label.setAttribute("y", String(y + 3));
    label.setAttribute("class", "trend-axis");
    label.textContent = String(Math.round(max - (max / 3) * i));
    svg.append(label);
  }

  line((point) => point.total, "rgba(147,164,194,0.5)");
  line((point) => point.succeeded, "#3ddc97");
  line((point) => point.failed, "#ff6b7d");
  line((point) => point.ambiguous, "#ffb648");

  points.forEach((point, index) => {
    if (index % 3 !== 0 && index !== points.length - 1) return;
    const label = document.createElementNS("http://www.w3.org/2000/svg", "text");
    label.setAttribute("x", String(padding.left + index * step));
    label.setAttribute("y", String(height - 6));
    label.setAttribute("text-anchor", "middle");
    label.setAttribute("class", "trend-axis");
    label.textContent = point.date.slice(5);
    svg.append(label);
  });

  container.append(svg);
}

/* ------------------------------------------------------------------ */
/* Simulation                                                          */
/* ------------------------------------------------------------------ */

async function loadSimulation() {
  const catalogue = await apiGet(`${API}/simulation/scenarios`);
  state.scenarios = catalogue.scenarios || [];

  const select = $("#scenario-select");
  clear(select);
  for (const scenario of state.scenarios) {
    select.append(h("option", { value: scenario.name }, scenario.name));
  }

  const list = $("#scenario-list");
  clear(list);
  for (const scenario of state.scenarios) {
    list.append(
      h(
        "li",
        {},
        h("div", { class: "scenario-name" }, scenario.name),
        h("div", { class: "scenario-desc" }, scenario.description)
      )
    );
  }
}

function randomKey() {
  if (globalThis.crypto && typeof globalThis.crypto.randomUUID === "function") {
    return globalThis.crypto.randomUUID();
  }
  return `sim-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

async function submitSimulation(event) {
  event.preventDefault();
  const form = event.currentTarget;
  const data = new FormData(form);
  const result = $("#simulation-result");
  clear(result);
  result.append(h("div", { class: "muted" }, "Dispatching simulated operation…"));

  const headers = { "Idempotency-Key": randomKey() };
  const scenario = String(data.get("scenario"));
  if (scenario) headers["X-Simulation-Scenario"] = scenario;
  const clientId = String(data.get("clientId") || "").trim();
  if (clientId) headers["X-Client-Id"] = clientId;

  try {
    const operation = await apiPost(
      `${API}/payment-operations`,
      {
        amount: Number(data.get("amount")),
        currency: String(data.get("currency")),
        protocol: "simulated",
      },
      headers
    );
    clear(result);
    result.append(
      h(
        "div",
        { class: "result-card" },
        h(
          "div",
          { class: "row" },
          h("span", { class: "muted" }, "Result"),
          badge(operation.status)
        ),
        h("div", { class: "row" }, h("span", { class: "muted" }, "Reference"), h("span", { class: "mono" }, operation.reference)),
        h("div", { class: "row" }, h("span", { class: "muted" }, "Failure category"), h("span", {}, operation.failureCategory || "—")),
        h("div", { class: "row" }, h("span", { class: "muted" }, "Reason"), h("span", { class: "reason" }, operation.failureReason || "—")),
        h("div", { class: "row" }, h("span", { class: "muted" }, "Attempts"), h("span", {}, String(operation.retryCount))),
        operation.nextAttemptAt
          ? h("div", { class: "row" }, h("span", { class: "muted" }, "Next attempt"), h("span", {}, fmtTime(operation.nextAttemptAt)))
          : null,
        h(
          "div",
          { class: "row" },
          h("span", { class: "muted" }, "Details"),
          h("button", { type: "button", class: "link-btn", onclick: () => openDrawer(operation.id) }, "Open operation →")
        )
      )
    );

    if (operation.status === "RETRY_SCHEDULED") {
      result.append(
        h("p", { class: "muted small" }, "The retry worker will dispatch the next attempt after the backoff delay.")
      );
    }
    if (operation.status === "UNKNOWN") {
      result.append(
        h("p", { class: "muted small" }, "The outcome is ambiguous. Reconciliation will ask the provider what happened; no retry is dispatched.")
      );
    }
    loadOverview().catch(showError);
  } catch (error) {
    clear(result);
    showError(error);
  }
}

/* ------------------------------------------------------------------ */
/* Health                                                              */
/* ------------------------------------------------------------------ */

async function loadHealth() {
  const health = await apiGet(`${API}/dashboard/health`);

  const stats = $("#health-stats");
  clear(stats);
  const workerEntries = Object.entries(health.workers || {});
  const workersUp = workerEntries.filter(([, worker]) => worker.status === "UP").length;

  stats.append(
    statCard("Overall", health.status, "database-dependent", health.status === "UP" ? "ok" : "warn"),
    statCard("API", health.api, "serving this page"),
    statCard("Database", health.database, "SELECT 1 probe", health.database === "UP" ? "ok" : "bad"),
    statCard("Metrics", health.metrics, "Micrometer / Prometheus"),
    statCard("Workers", `${workersUp}/${workerEntries.length}`, "reporting UP")
  );

  const container = $("#workers-table");
  clear(container);

  if (workerEntries.length === 0) {
    container.append(h("div", { class: "empty" }, "No worker has reported yet."));
    return;
  }

  container.append(
    h(
      "table",
      {},
      h("thead", {}, h("tr", {}, ["Worker", "Status", "Last run", "Batch", "Last failure"].map((title) => h("th", { scope: "col" }, title)))),
      h(
        "tbody",
        {},
        workerEntries.map(([name, worker]) =>
          h(
            "tr",
            {},
            h("td", { class: "mono" }, name),
            h("td", {}, h("span", { class: "health-pill", dataset: { state: worker.status } }, worker.status)),
            h("td", { class: "muted-cell" }, fmtTime(worker.lastRunAt)),
            h("td", {}, String(worker.lastBatchSize || 0)),
            h("td", { class: "muted-cell" }, fmtTime(worker.lastFailureAt))
          )
        )
      )
    )
  );

  const dot = $("#api-dot");
  const label = $("#api-label");
  dot.className = `dot ${health.status === "UP" ? "up" : "down"}`;
  label.textContent = health.status === "UP" ? "API connected" : "Degraded";
}

/* ------------------------------------------------------------------ */
/* Operation detail drawer                                             */
/* ------------------------------------------------------------------ */

async function openDrawer(operationId) {
  state.drawerOperationId = operationId;
  const drawer = $("#drawer");
  const backdrop = $("#drawer-backdrop");
  drawer.hidden = false;
  backdrop.hidden = false;
  drawer.setAttribute("aria-hidden", "false");
  document.body.style.overflow = "hidden";

  $("#drawer-title").textContent = "Loading…";
  const body = $("#drawer-body");
  skeleton(body, 4);

  try {
    const [operation, events, attempts, reconciliations] = await Promise.all([
      apiGet(`${API}/payment-operations/${operationId}`),
      apiGet(`${API}/payment-operations/${operationId}/events`),
      apiGet(`${API}/payment-operations/${operationId}/attempts`),
      apiGet(`${API}/payment-operations/${operationId}/reconciliations`),
    ]);
    renderDrawer(operation, events, attempts, reconciliations);
  } catch (error) {
    clear(body);
    body.append(h("div", { class: "empty" }, error.message || "Could not load the operation."));
  }
}

function closeDrawer() {
  state.drawerOperationId = null;
  $("#drawer").hidden = true;
  $("#drawer-backdrop").hidden = true;
  $("#drawer").setAttribute("aria-hidden", "true");
  document.body.style.overflow = "";
}

function renderDrawer(operation, events, attempts, reconciliations) {
  $("#drawer-title").textContent = operation.reference;
  const body = $("#drawer-body");
  clear(body);

  body.append(
    h(
      "div",
      { class: "detail-grid" },
      detailItem("Status", badge(operation.status)),
      detailItem("Amount", fmtAmount(operation.amount, operation.currency)),
      detailItem("Protocol", h("span", { class: "mono" }, operation.protocol)),
      detailItem("Attempts", String(operation.retryCount)),
      detailItem("Provider reference", operation.providerReference || "—"),
      detailItem("Failure category", operation.failureCategory || "—"),
      detailItem("Created", fmtTime(operation.createdAt)),
      detailItem("Updated", fmtTime(operation.updatedAt)),
      operation.nextAttemptAt ? detailItem("Next attempt", fmtTime(operation.nextAttemptAt)) : null,
      operation.simulationScenario ? detailItem("Simulation", operation.simulationScenario) : null,
      detailItem("Operation id", h("span", { class: "mono" }, shortId(operation.id))),
      detailItem("Idempotency", "protected")
    )
  );

  if (operation.failureReason) {
    body.append(
      h(
        "div",
        { class: "drawer-section" },
        h("h3", {}, "Failure detail"),
        h("div", { class: "reason" }, operation.failureReason)
      )
    );
  }

  if (operation.status === "UNKNOWN" || operation.status === "REQUIRES_RECONCILIATION") {
    body.append(
      h(
        "div",
        { class: "drawer-section" },
        h("h3", {}, "Reconciliation"),
        h(
          "p",
          { class: "muted small" },
          "Asks the provider what happened. It never re-dispatches the payment and never assumes a timeout means failure."
        ),
        h(
          "button",
          {
            type: "button",
            class: "btn btn-primary",
            onclick: async (event) => {
              event.currentTarget.disabled = true;
              try {
                await apiPost(`${API}/payment-operations/${operation.id}/reconcile`);
                await openDrawer(operation.id);
                refreshCurrentView();
              } catch (error) {
                showError(error);
              } finally {
                event.currentTarget.disabled = false;
              }
            },
          },
          "Reconcile now"
        )
      )
    );
  }

  body.append(
    h(
      "div",
      { class: "drawer-section" },
      h("h3", {}, "State transitions"),
      events.length === 0
        ? h("div", { class: "empty" }, "No transitions recorded.")
        : h(
            "ul",
            { class: "timeline" },
            events.map((event) =>
              h(
                "li",
                {},
                h("div", {}, `${event.fromStatus || "—"} → ${event.toStatus}`),
                h("div", { class: "meta" }, `${event.actor} · ${event.reasonCode || ""} · ${fmtTime(event.occurredAt)}`)
              )
            )
          )
    )
  );

  body.append(
    h(
      "div",
      { class: "drawer-section" },
      h("h3", {}, "Provider attempts"),
      attempts.length === 0
        ? h("div", { class: "empty" }, "No provider attempt yet.")
        : h(
            "table",
            {},
            h("thead", {}, h("tr", {}, ["#", "Outcome", "Category", "Latency", "Started", "Finished"].map((title) => h("th", { scope: "col" }, title)))),
            h(
              "tbody",
              {},
              attempts.map((attempt) =>
                h(
                  "tr",
                  {},
                  h("td", {}, String(attempt.attemptNumber)),
                  h("td", {}, attempt.outcome || "IN_FLIGHT"),
                  h("td", { class: "muted-cell" }, attempt.failureCategory || "—"),
                  h("td", {}, attempt.latencyMs === null || attempt.latencyMs === undefined ? "—" : `${attempt.latencyMs} ms`),
                  h("td", { class: "muted-cell" }, fmtTime(attempt.startedAt)),
                  h("td", { class: "muted-cell" }, fmtTime(attempt.finishedAt))
                )
              )
            )
          )
    )
  );

  body.append(
    h(
      "div",
      { class: "drawer-section" },
      h("h3", {}, "Reconciliation history"),
      reconciliations.length === 0
        ? h("div", { class: "empty" }, "No reconciliation lookup yet.")
        : h(
            "table",
            {},
            h("thead", {}, h("tr", {}, ["#", "Outcome", "Source", "Detail", "Finished"].map((title) => h("th", { scope: "col" }, title)))),
            h(
              "tbody",
              {},
              reconciliations.map((entry) =>
                h(
                  "tr",
                  {},
                  h("td", {}, String(entry.number)),
                  h("td", {}, entry.outcome),
                  h("td", { class: "muted-cell" }, entry.source),
                  h("td", { class: "muted-cell" }, entry.detail || "—"),
                  h("td", { class: "muted-cell" }, fmtTime(entry.finishedAt))
                )
              )
            )
          )
    )
  );
}

function detailItem(label, value) {
  return h(
    "div",
    { class: "detail-item" },
    h("div", { class: "k" }, label),
    h("div", { class: "v" }, value)
  );
}

/* ------------------------------------------------------------------ */
/* Navigation and refresh                                              */
/* ------------------------------------------------------------------ */

function refreshCurrentView() {
  clearError();
  const view = state.view;
  const loader = {
    overview: loadOverview,
    operations: loadOperations,
    analytics: loadAnalytics,
    simulation: loadSimulation,
    health: loadHealth,
  }[view];

  $("#updated").textContent = `Updated ${new Date().toLocaleTimeString()}`;

  Promise.resolve()
    .then(loader)
    .then(() => {
      $("#api-dot").className = "dot up";
      $("#api-label").textContent = "API connected";
    })
    .catch((error) => {
      showError(error);
      $("#api-dot").className = "dot down";
      $("#api-label").textContent = "API unavailable";
    });
}

function switchView(view) {
  state.view = view;
  for (const button of $$(".nav-item")) {
    button.classList.toggle("is-active", button.dataset.view === view);
  }
  for (const section of $$(".view")) {
    section.hidden = section.id !== `view-${view}`;
  }
  const [title, subtitle] = VIEW_META[view];
  $("#view-title").textContent = title;
  $("#view-subtitle").textContent = subtitle;
  window.scrollTo({ top: 0, behavior: "instant" in window ? "instant" : "auto" });
  refreshCurrentView();
}

function readFilters() {
  const form = $("#filters");
  const data = new FormData(form);
  const filters = {};
  for (const key of ["q", "status", "protocol"]) {
    const value = String(data.get(key) || "").trim();
    if (value) filters[key] = value;
  }
  for (const [field, key] of [["from", "from"], ["to", "to"]]) {
    const value = String(data.get(field) || "");
    if (value) filters[key] = new Date(value).toISOString();
  }
  return filters;
}

function bindEvents() {
  for (const button of $$(".nav-item")) {
    button.addEventListener("click", () => switchView(button.dataset.view));
  }
  for (const button of $$("[data-goto]")) {
    button.addEventListener("click", () => switchView(button.dataset.goto));
  }

  $("#refresh").addEventListener("click", refreshCurrentView);
  $("#filters").addEventListener("submit", (event) => {
    event.preventDefault();
    state.filters = readFilters();
    state.page = 0;
    loadOperations().catch(showError);
  });
  $("#filters-reset").addEventListener("click", () => {
    $("#filters").reset();
    state.filters = {};
    state.page = 0;
    loadOperations().catch(showError);
  });
  $("#prev-page").addEventListener("click", () => {
    if (state.page > 0) {
      state.page -= 1;
      loadOperations().catch(showError);
    }
  });
  $("#next-page").addEventListener("click", () => {
    state.page += 1;
    loadOperations().catch(showError);
  });

  $("#simulation-form").addEventListener("submit", submitSimulation);

  $("#drawer-close").addEventListener("click", closeDrawer);
  $("#drawer-backdrop").addEventListener("click", closeDrawer);
  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && !$("#drawer").hidden) closeDrawer();
  });

  document.addEventListener("visibilitychange", () => {
    if (document.hidden) return;
    if (state.view === "overview" || state.view === "health") refreshCurrentView();
  });
}

function startPolling() {
  if (state.pollTimer) clearInterval(state.pollTimer);
  state.pollTimer = setInterval(() => {
    if (document.hidden) return;
    if (state.view === "overview") loadOverview().catch(() => {});
  }, 10_000);
}

function initialView() {
  const params = new URLSearchParams(window.location.search);
  const requested = params.get("view");
  return Object.prototype.hasOwnProperty.call(VIEW_META, requested) ? requested : "overview";
}

bindEvents();
switchView(initialView());
startPolling();

// Deep link straight to an operation's details, useful for sharing and for
// documentation screenshots.
const deepLinkOperation = new URLSearchParams(window.location.search).get("operation");
if (deepLinkOperation) {
  openDrawer(deepLinkOperation);
}
