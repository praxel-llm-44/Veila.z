import Anthropic from "@anthropic-ai/sdk";
import { betaZodOutputFormat } from "@anthropic-ai/sdk/helpers/beta/zod";
import { CATEGORY_IDS, PolicySchema, type Policy } from "./policy";

/**
 * Layer 4 ("the brain in the background"): turns rules written in free
 * language into a strict Policy object. This runs once when rules are saved,
 * never in the blocking path on the phone.
 */

const SYSTEM_PROMPT = `You configure Veila, a phone content filter used by parents and by adults who want a clean screen.
You receive rules written in free language (usually Hebrew, sometimes English) and turn them into a filtering policy.

How to fill the policy:
- categories: for each category choose "block" (hide fully), "blur" (blur with an explanation, e.g. borderline or ads) or "allow".
  Categories: ${CATEGORY_IDS.join(", ")}.
  Anything the person did not mention keeps a sensible default for their mode: for a child, lean protective; for an adult protecting themselves, block nudity and blur suggestive content and immodest ads, allow the rest unless asked.
- mode: "parent" when a parent configures a child's device, otherwise "self".
- sensitivity: "strict" when they ask for maximum protection or the user is a young child, "relaxed" when they ask for minimal interference, otherwise "balanced".
- blocked_domains / allowed_domains: bare domains only (e.g. "tiktok.com"), only those the rules name or clearly imply.
- blocked_apps / allowed_apps: app names as people say them (e.g. "TikTok", "Instagram", "YouTube").
- blocked_keywords: specific words or phrases the person asked to hide.
- block_message_he / block_message_en: the short message shown on the blur. For parent mode say the parents limited this content; for self mode say the user chose to block it. Warm and non-judgmental, one sentence.
- summary_he: one or two plain Hebrew sentences that summarize what will be blocked and allowed, so the person can check it was understood.

Do not invent restrictions the person did not ask for beyond the mode defaults. If an instruction is ambiguous, choose the more protective reading and mention it in summary_he.`;

let client: Anthropic | null = null;
function getClient(): Anthropic {
  client ??= new Anthropic();
  return client;
}

export class CompileError extends Error {
  constructor(
    message: string,
    readonly status: number,
  ) {
    super(message);
  }
}

export async function compileRules(rulesText: string): Promise<Policy> {
  if (!process.env.ANTHROPIC_API_KEY) {
    throw new CompileError("The AI key is not set on the server yet (ANTHROPIC_API_KEY).", 503);
  }
  let response;
  try {
    response = await getClient().beta.messages.parse({
      model: "claude-opus-5-5",
      max_tokens: 16000,
      output_config: {
        effort: "low",
        format: betaZodOutputFormat(PolicySchema),
      },
      betas: ["server-side-fallback-2026-07-01"],
      fallbacks: "default",
      system: SYSTEM_PROMPT,
      messages: [{ role: "user", content: rulesText }],
    });
  } catch (error) {
    if (error instanceof Anthropic.AuthenticationError) {
      throw new CompileError("The AI key on the server is missing or invalid.", 503);
    } else if (error instanceof Anthropic.RateLimitError) {
      throw new CompileError("The AI service is busy. Try again in a minute.", 429);
    } else if (error instanceof Anthropic.BadRequestError) {
      console.error("Claude API 400", error.message);
      throw new CompileError(`AI service rejected the request: ${error.message}`, 502);
    } else if (error instanceof Anthropic.APIError) {
      console.error("Claude API error", error.status, error.message);
      throw new CompileError(`AI service error (${error.status}).`, 502);
    }
    throw error;
  }

  if (response.stop_reason === "refusal") {
    throw new CompileError("The AI could not process these rules. Try rephrasing them.", 422);
  }
  if (response.stop_reason === "max_tokens" || !response.parsed_output) {
    throw new CompileError("The AI returned an incomplete policy. Try again.", 502);
  }
  return response.parsed_output;
}
