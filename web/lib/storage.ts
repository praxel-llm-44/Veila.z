"use client";

import { DEFAULT_POLICY, PolicySchema, type Policy } from "./policy";

const KEY = "veila.policy.v1";

export function loadPolicy(): Policy {
  if (typeof window === "undefined") return DEFAULT_POLICY;
  try {
    const raw = window.localStorage.getItem(KEY);
    if (!raw) return DEFAULT_POLICY;
    const parsed = PolicySchema.safeParse(JSON.parse(raw));
    return parsed.success ? parsed.data : DEFAULT_POLICY;
  } catch {
    return DEFAULT_POLICY;
  }
}

export function savePolicy(policy: Policy) {
  window.localStorage.setItem(KEY, JSON.stringify(policy));
}
