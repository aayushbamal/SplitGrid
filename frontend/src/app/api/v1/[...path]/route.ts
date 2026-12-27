import { NextRequest, NextResponse } from 'next/server';

const UPSTREAM_TIMEOUT_MS = 15_000; // Strictly higher than backend 8s budget
const SAFE_SEGMENT = /^[A-Za-z0-9._-]+$/;

const FORWARD_REQUEST_HEADERS = ['authorization', 'content-type', 'idempotency-key', 'accept'];
const FORWARD_RESPONSE_HEADERS = ['content-type', 'x-request-id', 'idempotency-replayed', 'retry-after'];

function getUpstreamBase(): string {
  const configured = process.env.API_UPSTREAM || 'http://127.0.0.1:8080';
  return configured.replace(/\/+$/, '');
}

async function proxy(request: NextRequest, context: { params: Promise<{ path: string[] }> }) {
  const { path } = await context.params;
  if (!path || path.length === 0 || path.some((seg) => !SAFE_SEGMENT.test(seg) || seg === '.' || seg === '..')) {
    return NextResponse.json(
      {
        code: 'INVALID_INPUT',
        message: 'Invalid API path.',
        requestId: crypto.randomUUID(),
        retryable: false,
      },
      { status: 400, headers: { 'Cache-Control': 'no-store' } }
    );
  }

  const upstreamUrl = new URL(`${getUpstreamBase()}/api/v1/${path.join('/')}`);
  request.nextUrl.searchParams.forEach((value, key) => {
    upstreamUrl.searchParams.append(key, value);
  });

  const headers = new Headers();
  for (const name of FORWARD_REQUEST_HEADERS) {
    const val = request.headers.get(name);
    if (val) {
      headers.set(name, val);
    }
  }

  const isBodyMethod = request.method === 'POST' || request.method === 'PUT' || request.method === 'PATCH';
  const body = isBodyMethod ? await request.arrayBuffer() : undefined;

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), UPSTREAM_TIMEOUT_MS);

  try {
    const upstreamRes = await fetch(upstreamUrl.toString(), {
      method: request.method,
      headers,
      body,
      cache: 'no-store',
      signal: controller.signal,
      redirect: 'manual',
    });

    const outHeaders = new Headers();
    outHeaders.set('Cache-Control', 'no-store');
    outHeaders.set('Pragma', 'no-cache');
    for (const name of FORWARD_RESPONSE_HEADERS) {
      const val = upstreamRes.headers.get(name);
      if (val) {
        outHeaders.set(name, val);
      }
    }

    const resBody = await upstreamRes.arrayBuffer();
    return new NextResponse(resBody, {
      status: upstreamRes.status,
      headers: outHeaders,
    });
  } catch {
    const opKey = request.headers.get('idempotency-key');
    const isUuid = opKey && /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(opKey);
    const payload: Record<string, unknown> = {
      code: isBodyMethod ? 'UNKNOWN_OUTCOME' : 'RETRY_LATER',
      message: isBodyMethod
        ? 'Connection to API lost. Check payment status before retrying.'
        : 'API is temporarily unreachable.',
      requestId: crypto.randomUUID(),
      retryable: true,
    };
    if (isBodyMethod && isUuid) {
      payload.operationId = opKey.toLowerCase();
    }
    return NextResponse.json(payload, {
      status: 503,
      headers: { 'Cache-Control': 'no-store' },
    });
  } finally {
    clearTimeout(timer);
  }
}

export async function GET(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  return proxy(req, ctx);
}

export async function POST(req: NextRequest, ctx: { params: Promise<{ path: string[] }> }) {
  return proxy(req, ctx);
}
