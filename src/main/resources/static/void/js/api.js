let csrf;
let unauthorized = () => {};

export class ApiError extends Error {
  constructor(status, body) {
    const fallback = "The request could not be completed.";
    const details = body?.errors?.map(({ field, message }) => `${field}: ${message}`).join(" ");
    super(status >= 500 ? "The server could not complete the request." : details || body?.detail || fallback);
    this.status = status;
    this.type = body?.type;
  }

  get feedback() {
    if (this.type === "urn:incident-management:problem:csrf") {
      return "The security token expired. Try the action again.";
    }
    return this.message;
  }
}

export function onUnauthorized(callback) {
  unauthorized = callback;
}

async function request(path, { method = "GET", body, token, signal } = {}) {
  const headers = { Accept: "application/json, application/problem+json" };
  if (token) headers[token.headerName] = token.token;
  if (body !== undefined && !(body instanceof URLSearchParams)) {
    headers["Content-Type"] = "application/json";
    body = JSON.stringify(body);
  }
  let response;
  try {
    response = await fetch(`/api${path}`, {
      method, body, headers, signal, credentials: "same-origin", mode: "same-origin", cache: "no-store",
      redirect: "error",
    });
  } catch (error) {
    if (signal?.aborted) throw error;
    throw new Error("Connection unavailable. Check your connection and try again.");
  }
  if (response.status === 204) return;
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new ApiError(response.status, data);
  return data;
}

export async function read(path, signal) {
  try {
    return await request(path, { signal });
  } catch (error) {
    if (error.status === 401 && !signal?.aborted) {
      csrf = undefined;
      unauthorized();
    }
    throw error;
  }
}

async function token() {
  csrf ??= await request("/auth/csrf");
  return csrf;
}

export async function write(method, path, body) {
  try {
    return await request(path, { method, body, token: await token() });
  } catch (error) {
    if (error.status === 403) csrf = undefined;
    if (error.status === 401) {
      csrf = undefined;
      unauthorized();
    }
    throw error;
  }
}

export function restore() {
  return request("/auth/me");
}

export async function signIn(email, password) {
  csrf = undefined;
  try {
    await token();
  } catch (error) {
    // The server invalidates a revoked cookie on the first safe token request.
    if (error.status !== 401) throw error;
  }
  await request("/auth/login", {
    method: "POST", body: new URLSearchParams({ email, password }), token: await token(),
  });
  csrf = undefined;
  return restore();
}

export function forgetToken() {
  csrf = undefined;
}

export function query(path, params) {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== "" && value != null) search.set(key, value);
  }
  return `${path}?${search}`;
}
