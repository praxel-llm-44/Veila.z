import { NextResponse } from "next/server";
import { CompileError, compileRules } from "@/lib/compile";

export const runtime = "nodejs";
export const maxDuration = 60;

const MAX_RULES_LENGTH = 4000;

export async function POST(request: Request) {
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return NextResponse.json({ error: "Body must be JSON." }, { status: 400 });
  }

  const rules =
    typeof body === "object" && body !== null && "rules" in body && typeof body.rules === "string"
      ? body.rules.trim()
      : "";

  if (!rules) {
    return NextResponse.json({ error: "Write at least one rule." }, { status: 400 });
  }
  if (rules.length > MAX_RULES_LENGTH) {
    return NextResponse.json(
      { error: `Rules are too long (max ${MAX_RULES_LENGTH} characters).` },
      { status: 400 },
    );
  }

  try {
    const policy = await compileRules(rules);
    return NextResponse.json({ policy });
  } catch (error) {
    if (error instanceof CompileError) {
      return NextResponse.json({ error: error.message }, { status: error.status });
    }
    console.error("compile failed", error);
    return NextResponse.json({ error: "Unexpected server error." }, { status: 500 });
  }
}
