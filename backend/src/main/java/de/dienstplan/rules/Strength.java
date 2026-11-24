package de.dienstplan.rules;

/** HARD = never broken (a plan breaking one is never suggested). SOFT = kept where possible, with a weight. */
public enum Strength {
    HARD, SOFT
}
