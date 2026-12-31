import { createApiClient } from "./api-client.mjs";
import { downloadQrPng } from "./qr-code.mjs";
import { isCurrentStatsRequest } from "./stats-request.mjs";

const state = {
    client: null,
    generation: 0,
    page: 0,
    pageData: null,
    loading: false,
    saving: false,
    statsAlias: null,
    statsLoading: false,
    statsData: null,
    statsRequestId: 0,
    message: "",
    messageType: "info"
};

const keyForm = document.querySelector("#key-form");
const keyInput = document.querySelector("#api-key");
const disconnectButton = document.querySelector("#disconnect");
const createForm = document.querySelector("#create-form");
const refreshButton = document.querySelector("#refresh");
const statusMessage = document.querySelector("#status-message");
const linksBody = document.querySelector("#links-body");
const pageLabel = document.querySelector("#page-label");
const previousButton = document.querySelector("#previous-page");
const nextButton = document.querySelector("#next-page");
const totalLinks = document.querySelector("#total-links");
const pageClicks = document.querySelector("#page-clicks");

function setMessage(message, type = "info") {
    state.message = message;
    state.messageType = type;
    statusMessage.textContent = message;
    statusMessage.className = `status-message ${type}`;
    statusMessage.hidden = message === "";
}

function makeElement(tag, className, text) {
    const element = document.createElement(tag);
    if (className) {
        element.className = className;
    }
    if (text !== undefined) {
        element.textContent = text;
    }
    return element;
}

function formatDate(value) {
    if (!value) {
        return "—";
    }
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? "—" : date.toLocaleString();
}

function makeCell(text, className) {
    const cell = makeElement("td", className, text);
    return cell;
}

function makeShortLink(link) {
    const cell = makeElement("td", "short-link-cell");
    const destination = makeElement("a", "short-link", link.shortUrl);
    destination.href = link.shortUrl;
    destination.target = "_blank";
    destination.rel = "noopener noreferrer";
    cell.append(destination);
    return cell;
}

function makeActions(link) {
    const cell = makeElement("td", "actions-cell");
    const statsButton = makeElement(
        "button",
        "button button-quiet button-small",
        state.statsAlias === link.alias ? "Hide clicks" : "View clicks"
    );
    statsButton.type = "button";
    statsButton.disabled = !state.client || state.loading || state.saving;
    statsButton.addEventListener("click", () => toggleStats(link.alias));
    cell.append(statsButton);

    if (link.active) {
        const qrButton = makeElement("button", "button button-quiet button-small", "QR PNG");
        qrButton.type = "button";
        qrButton.disabled = !state.client || state.loading || state.saving;
        qrButton.setAttribute("aria-label", `Download QR code for ${link.alias}`);
        qrButton.addEventListener("click", async () => {
            try {
                const safeAlias = link.alias.replace(/[^A-Za-z0-9_-]/g, "_");
                await downloadQrPng(link.shortUrl, `${safeAlias}-qr.png`);
                setMessage(`Downloaded a QR code for ${link.alias}. The code contains only its short URL.`, "success");
            } catch (error) {
                setMessage(error.message || "Unable to generate a QR code for this short URL.", "error");
            }
        });
        cell.append(qrButton);

        const deactivateButton = makeElement("button", "button button-danger button-small", "Deactivate");
        deactivateButton.type = "button";
        deactivateButton.disabled = !state.client || state.loading || state.saving;
        deactivateButton.addEventListener("click", () => deactivateLink(link.alias));
        cell.append(deactivateButton);
    } else {
        cell.append(makeElement("span", "badge badge-muted", "Inactive"));
    }
    return cell;
}

function renderStatsRow(alias) {
    const row = document.createElement("tr");
    row.className = "stats-row";
    const cell = document.createElement("td");
    cell.colSpan = 6;

    if (state.statsLoading) {
        cell.append(makeElement("p", "muted", "Loading click activity…"));
    } else if (state.statsData) {
        const summary = makeElement("div", "stats-summary");
        summary.append(makeElement("strong", "", `${state.statsData.totalClicks.toLocaleString()} total clicks`));
        summary.append(makeElement("span", "muted", `Last click: ${formatDate(state.statsData.lastClickedAt)}`));
        cell.append(summary);

        if (state.statsData.clicksByDay.length === 0) {
            cell.append(makeElement("p", "muted", "No daily click activity in the current reporting window."));
        } else {
            const dailyList = makeElement("ul", "daily-clicks");
            for (const day of state.statsData.clicksByDay) {
                const item = document.createElement("li");
                item.append(makeElement("span", "", day.day));
                item.append(makeElement("strong", "", day.clicks.toLocaleString()));
                dailyList.append(item);
            }
            cell.append(dailyList);
        }
    } else {
        cell.append(makeElement("p", "muted", "Click activity is not available for this link."));
    }
    row.append(cell);
    return row;
}

function renderLinks() {
    linksBody.replaceChildren();

    if (state.loading) {
        const row = document.createElement("tr");
        const cell = makeElement("td", "table-empty", "Loading your links…");
        cell.colSpan = 6;
        row.append(cell);
        linksBody.append(row);
    } else if (!state.pageData || state.pageData.content.length === 0) {
        const row = document.createElement("tr");
        const cell = makeElement(
            "td",
            "table-empty",
            state.client ? "No links on this page yet. Create your first short link above." : "Connect an API key to see your links."
        );
        cell.colSpan = 6;
        row.append(cell);
        linksBody.append(row);
    } else {
        for (const link of state.pageData.content) {
            const row = document.createElement("tr");
            row.append(makeCell(link.alias, "alias-cell"));
            row.append(makeCell(link.originalUrl, "url-cell"));
            row.append(makeShortLink(link));
            row.append(makeCell(link.clickCount.toLocaleString(), "number-cell"));
            row.append(makeCell(formatDate(link.createdAt), "date-cell"));
            row.append(makeActions(link));
            linksBody.append(row);
            if (state.statsAlias === link.alias) {
                linksBody.append(renderStatsRow(link.alias));
            }
        }
    }

    const pageData = state.pageData;
    pageLabel.textContent = pageData
        ? `Page ${pageData.number + 1} of ${Math.max(pageData.totalPages, 1)}`
        : "Page —";
    totalLinks.textContent = pageData ? pageData.totalElements.toLocaleString() : "—";
    pageClicks.textContent = pageData
        ? pageData.content.reduce((sum, link) => sum + link.clickCount, 0).toLocaleString()
        : "—";
    previousButton.disabled = !state.client || state.loading || state.page === 0;
    nextButton.disabled = !state.client || state.loading || !pageData || state.page + 1 >= pageData.totalPages;
    refreshButton.disabled = !state.client || state.loading;
    disconnectButton.disabled = !state.client || state.loading || state.saving || state.statsLoading;
    keyForm.querySelector("button[type=submit]").disabled = Boolean(state.client) || state.loading;
    keyInput.disabled = Boolean(state.client) || state.loading;
    createForm.querySelector("button[type=submit]").disabled = !state.client || state.saving;
}

async function loadLinks(page = state.page) {
    if (!state.client) {
        return;
    }
    const client = state.client;
    const generation = state.generation;
    state.loading = true;
    renderLinks();
    try {
        const pageData = await client.listLinks(page);
        if (generation !== state.generation || client !== state.client) {
            return false;
        }
        state.page = page;
        state.pageData = pageData;
        state.statsAlias = null;
        state.statsRequestId += 1;
        state.statsLoading = false;
        state.statsData = null;
        return true;
    } catch (error) {
        if (generation === state.generation) {
            setMessage(error.message || "Unable to load links.", "error");
        }
        return false;
    } finally {
        if (generation === state.generation) {
            state.loading = false;
            renderLinks();
        }
    }
}

async function toggleStats(alias) {
    if (state.statsAlias === alias) {
        state.statsRequestId += 1;
        state.statsAlias = null;
        state.statsLoading = false;
        state.statsData = null;
        renderLinks();
        return;
    }
    const requestId = ++state.statsRequestId;
    state.statsAlias = alias;
    state.statsData = null;
    state.statsLoading = true;
    renderLinks();
    const client = state.client;
    const generation = state.generation;
    const isCurrentRequest = () =>
        isCurrentStatsRequest(state, client, generation, requestId);
    try {
        const statsData = await client.getStats(alias);
        if (isCurrentRequest() && state.statsAlias === alias) {
            state.statsData = statsData;
        }
    } catch (error) {
        if (isCurrentRequest() && state.statsAlias === alias) {
            setMessage(error.message || "Unable to load click activity.", "error");
            state.statsAlias = null;
        }
    } finally {
        if (isCurrentRequest()) {
            state.statsLoading = false;
            renderLinks();
        }
    }
}

async function deactivateLink(alias) {
    if (!state.client || !window.confirm(`Deactivate ${alias}? Its short URL will stop redirecting.`)) {
        return;
    }
    const generation = state.generation;
    state.saving = true;
    renderLinks();
    try {
        await state.client.deactivateLink(alias);
        setMessage(`${alias} is now inactive.`, "success");
        await loadLinks(state.page);
    } catch (error) {
        setMessage(error.message || "Unable to deactivate this link.", "error");
    } finally {
        if (generation === state.generation) {
            state.saving = false;
            renderLinks();
        }
    }
}

keyForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    const apiKey = keyInput.value.trim();
    if (!apiKey) {
        setMessage("Enter an API key to connect.", "error");
        return;
    }
    state.generation += 1;
    const generation = state.generation;
    const candidate = createApiClient(apiKey);
    state.client = null;
    state.page = 0;
    state.pageData = null;
    state.statsRequestId += 1;
    state.statsAlias = null;
    state.statsLoading = false;
    state.statsData = null;
    state.loading = true;
    keyInput.value = "";
    setMessage("Checking the API key…");
    renderLinks();
    try {
        const pageData = await candidate.listLinks(0);
        if (generation !== state.generation) {
            return;
        }
        state.client = candidate;
        state.page = 0;
        state.pageData = pageData;
        setMessage("Connected. Your API key stays in this tab's memory and is not saved.", "success");
    } catch (error) {
        if (generation === state.generation) {
            setMessage(error.message || "Unable to connect with this API key.", "error");
        }
    } finally {
        if (generation === state.generation) {
            state.loading = false;
            renderLinks();
        }
    }
});

disconnectButton.addEventListener("click", () => {
    state.generation += 1;
    state.client = null;
    state.page = 0;
    state.pageData = null;
    state.statsRequestId += 1;
    state.statsAlias = null;
    state.statsData = null;
    state.loading = false;
    state.statsLoading = false;
    setMessage("Disconnected. Enter an API key to reconnect.");
    renderLinks();
});

createForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (!state.client || state.saving) {
        return;
    }
    const formData = new FormData(createForm);
    const link = { originalUrl: String(formData.get("originalUrl")).trim() };
    let destination;
    try {
        destination = new URL(link.originalUrl);
    } catch {
        setMessage("Enter a valid absolute HTTP or HTTPS destination URL.", "error");
        return;
    }
    if (destination.protocol !== "http:" && destination.protocol !== "https:") {
        setMessage("Destination URLs must use HTTP or HTTPS.", "error");
        return;
    }
    const customAlias = String(formData.get("customAlias")).trim();
    const expiresLocal = String(formData.get("expiresAt"));
    if (customAlias) {
        link.customAlias = customAlias;
    }
    if (expiresLocal) {
        const expiresAt = new Date(expiresLocal);
        if (Number.isNaN(expiresAt.getTime())) {
            setMessage("Enter a valid expiration date and time.", "error");
            return;
        }
        link.expiresAt = expiresAt.toISOString();
    }

    const generation = state.generation;
    state.saving = true;
    renderLinks();
    try {
        const created = await state.client.createLink(link);
        createForm.reset();
        setMessage(`Created ${created.alias}.`, "success");
        await loadLinks(0);
    } catch (error) {
        setMessage(error.message || "Unable to create this link.", "error");
    } finally {
        if (generation === state.generation) {
            state.saving = false;
            renderLinks();
        }
    }
});

refreshButton.addEventListener("click", () => {
    setMessage("");
    loadLinks(state.page);
});
previousButton.addEventListener("click", () => {
    setMessage("");
    loadLinks(Math.max(0, state.page - 1));
});
nextButton.addEventListener("click", () => {
    setMessage("");
    loadLinks(state.page + 1);
});
renderLinks();
