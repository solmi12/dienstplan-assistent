/**
 * Monthly hours balance (Soll / Saldo VM / Ist / Saldo). Imported months keep the values as read; for months the
 * app plans itself the Soll comes from a formula LEARNED from the imported months and confirmed by the PDL (user
 * decision 2026-11-30): {@link de.dienstplan.balance.SollFormula} (pure) lists the plain formulas tried,
 * {@link de.dienstplan.balance.SollLearner} (pure) finds the one that matches the imported Soll values.
 */
package de.dienstplan.balance;
