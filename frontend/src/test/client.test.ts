import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, apiRequest } from '../api/client';
import { formatPaisa } from '../utils/format';

describe('API client CSRF and ProblemDetail handling', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
    vi.restoreAllMocks();
  });

  it('fetches /api/auth/csrf and attaches X-XSRF-TOKEN on mutations', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL, _init?: RequestInit) => {
      const url = String(input);
      if (url === '/api/auth/csrf') {
        document.cookie = 'XSRF-TOKEN=token-xyz-123; path=/';
        return new Response(null, { status: 200 });
      }
      return new Response(JSON.stringify({ id: 1, fullName: 'Guard', email: 'g@x.com', role: 'GUARD' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    });
    vi.stubGlobal('fetch', fetchMock);

    const res = await apiRequest<{ id: number }>('/api/auth/login', {
      method: 'POST',
      body: { email: 'g@x.com', password: 'pw' },
    });

    expect(res.id).toBe(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/csrf');

    const loginInit = fetchMock.mock.calls[1][1];
    expect(loginInit?.credentials).toBe('include');
    const headers = loginInit?.headers as Headers;
    expect(headers.get('X-XSRF-TOKEN')).toBe('token-xyz-123');
    expect(headers.get('Content-Type')).toBe('application/json');
  });

  it('parses RFC 9457 ProblemDetail detail and field errors map', async () => {
    document.cookie = 'XSRF-TOKEN=tok1; path=/';
    const fetchMock = vi.fn(async () => {
      return new Response(
        JSON.stringify({
          type: 'urn:smart-parking:problem:validation',
          title: 'Invalid Input',
          status: 400,
          detail: 'Validation failed',
          errors: {
            email: 'Email must be valid',
            password: 'Password must be between 8 and 100 characters',
          },
        }),
        {
          status: 400,
          headers: { 'Content-Type': 'application/problem+json' },
        }
      );
    });
    vi.stubGlobal('fetch', fetchMock);

    await expect(
      apiRequest('/api/auth/register', {
        method: 'POST',
        body: { fullName: 'A', email: 'bad', password: '123' },
      })
    ).rejects.toSatisfy((err: unknown) => {
      expect(err).toBeInstanceOf(ApiError);
      const apiErr = err as ApiError;
      expect(apiErr.status).toBe(400);
      expect(apiErr.detail).toBe('Validation failed');
      expect(apiErr.errors.email).toBe('Email must be valid');
      expect(apiErr.errors.password).toBe('Password must be between 8 and 100 characters');
      return true;
    });
  });

  it('formats integer paisa safely without float rounding drift', () => {
    expect(formatPaisa(0)).toBe('Rs 0.00');
    expect(formatPaisa(5000)).toBe('Rs 50.00');
    expect(formatPaisa(13005)).toBe('Rs 130.05');
  });
});
