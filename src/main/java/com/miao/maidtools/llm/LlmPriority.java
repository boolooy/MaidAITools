package com.miao.maidtools.llm;

/** Request classes for the single LLM gateway. P0 uses its own interactive hourly budget. */
public enum LlmPriority { P0_INTERACTIVE, P1_REACTION, P2_INTROSPECTION, P3_NARRATIVE }