import { Component } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

/** Switches between the rule catalogue, the staffing numbers, the stations and the Soll formula. */
@Component({
  selector: 'app-rules-tabs',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <nav class="tabs" aria-label="Regeln">
      <a
        routerLink="/regeln"
        routerLinkActive="active"
        [routerLinkActiveOptions]="{ exact: true }"
        ariaCurrentWhenActive="page"
        >Regeln</a
      >
      <a routerLink="/regeln/besetzung" routerLinkActive="active" ariaCurrentWhenActive="page"
        >Besetzung</a
      >
      <a routerLink="/regeln/stationen" routerLinkActive="active" ariaCurrentWhenActive="page"
        >Stationen</a
      >
      <a routerLink="/regeln/soll" routerLinkActive="active" ariaCurrentWhenActive="page"
        >Soll-Stunden</a
      >
    </nav>
  `,
  styles: `
    .tabs {
      display: inline-flex;
      gap: var(--s-1);
      margin-bottom: var(--s-4);
      padding: var(--s-1);
      border-radius: var(--r-pill);
      background: var(--c-surface-2);
      border: 1px solid var(--c-border);
    }
    a {
      padding: var(--s-1) var(--s-4);
      border-radius: var(--r-pill);
      color: var(--c-text-muted);
      font-weight: 600;
      text-decoration: none;
      &:hover {
        color: var(--c-text);
      }
      &.active {
        background: var(--c-surface);
        color: var(--c-text);
        box-shadow: var(--shadow-sm);
      }
    }
  `,
})
export class RulesTabs {}
