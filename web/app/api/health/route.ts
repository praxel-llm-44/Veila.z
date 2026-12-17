import { NextResponse } from "next/server";

export const dynamic = "force-dynamic";

export function GET() {
  return NextResponse.json({
    ok: true,
    service: "veila",
    ai_configured: Boolean(process.env.ANTHROPIC_API_KEY),
  });
}
