import { Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { findFeature } from '../../features';
import { Icon } from '../../shared/icon';

/** Placeholder page for features that are not built yet. The route passes `feature` (a path from FEATURES). */
@Component({
  selector: 'app-coming-soon',
  imports: [RouterLink, Icon],
  template: `
    @if (info(); as f) {
      <section class="wrap">
        <div class="icon-ring rise-in">
          <span class="pulse" aria-hidden="true"></span>
          <app-icon [name]="f.icon" [size]="40" />
        </div>
        <span class="badge rise-in" style="--i: 1">Geplant für Meilenstein {{ f.milestone }}</span>
        <h1 class="rise-in" style="--i: 2">{{ f.title }}</h1>
        <p class="rise-in" style="--i: 3">{{ f.description }}</p>
        <a class="back rise-in" style="--i: 4" routerLink="/">
          <app-icon name="arrow-left" [size]="18" />
          Zur Übersicht
        </a>
      </section>
    }
  `,
  styles: `
    .wrap {
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
      max-width: 32rem;
      margin: 0 auto;
      padding: var(--s-7) var(--s-4);
    }
    .icon-ring {
      position: relative;
      display: grid;
      place-items: center;
      width: 96px;
      height: 96px;
      border-radius: 50%;
      background: var(--c-primary-soft);
      color: var(--c-primary-strong);
      margin-bottom: var(--s-5);
    }
    .pulse {
      position: absolute;
      inset: 0;
      border-radius: 50%;
      border: 2px solid var(--c-primary);
      animation: pulse 2.4s var(--ease-out) infinite;
    }
    @keyframes pulse {
      from {
        transform: scale(1);
        opacity: 0.7;
      }
      to {
        transform: scale(1.6);
        opacity: 0;
      }
    }
    .badge {
      padding: 4px var(--s-3);
      border-radius: var(--r-pill);
      background: var(--c-accent-soft);
      font-size: 0.8125rem;
      font-weight: 600;
    }
    h1 {
      margin-top: var(--s-4);
      font-size: 2rem;
    }
    p {
      color: var(--c-text-muted);
      font-size: 1.0625rem;
    }
    .back {
      display: inline-flex;
      align-items: center;
      gap: var(--s-2);
      margin-top: var(--s-4);
      padding: var(--s-3) var(--s-5);
      border-radius: var(--r-pill);
      background: var(--c-primary);
      color: var(--c-on-primary);
      font-weight: 600;
      text-decoration: none;
      box-shadow: var(--shadow-md);
      transition:
        transform var(--d-base) var(--ease-spring),
        box-shadow var(--d-base);
    }
    .back:hover {
      transform: translateY(-2px);
      box-shadow: var(--shadow-lg);
    }
    .back:active {
      transform: scale(0.97);
    }
  `,
})
export class ComingSoon {
  readonly feature = input.required<string>();
  protected readonly info = computed(() => findFeature(this.feature()));
}
