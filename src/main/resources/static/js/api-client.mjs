const API_ROOT = "/api/v1";

export class ApiError extends Error {
    constructor(message, status) {
        super(message);
        this.name = "ApiError";
        this.status = status;
    }
}

export function createApiClient(apiKey, fetchImpl = globalThis.fetch) {
    if (typeof apiKey !== "string" || apiKey.trim() === "") {
        throw new TypeError("An API key is required");
    }

    async function request(path, options = {}) {
        const headers = new Headers(options.headers);
        headers.set("Authorization", `Bearer ${apiKey}`);
        if (options.body !== undefined) {
            headers.set("Content-Type", "application/json");
        }

        const response = await fetchImpl(`${API_ROOT}${path}`, {
            ...options,
            headers,
            credentials: "omit",
            cache: "no-store",
            redirect: "error"
        });

        if (!response.ok) {
            const problem = await response.json().catch(() => null);
            throw new ApiError(
                problem?.detail || problem?.title || `Request failed (${response.status})`,
                response.status
            );
        }

        if (response.status === 204) {
            return null;
        }
        return response.json();
    }

    return {
        listLinks(page = 0, size = 100) {
            return request(`/links?page=${page}&size=${size}`);
        },
        createLink(link) {
            return request("/links", {
                method: "POST",
                body: JSON.stringify(link)
            });
        },
        deactivateLink(alias) {
            return request(`/links/${encodeURIComponent(alias)}`, {
                method: "DELETE"
            });
        },
        getStats(alias) {
            return request(`/links/${encodeURIComponent(alias)}/stats`);
        }
    };
}
