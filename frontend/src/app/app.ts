import { Component } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { UserCard } from './auth/user-card';
import { FEATURES } from './features';
import { Icon, IconName } from './shared/icon';

interface NavItem {
  path: string;
  icon: IconName;
  label: string;
  shortLabel: string;
}

@Component({
  imports: [NgTemplateOutlet, RouterOutlet, RouterLink, RouterLinkActive, Icon, UserCard],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  protected readonly appName = 'Dienstplan-Assistent';

  protected readonly nav: NavItem[] = [
    { path: '/', icon: 'home', label: 'Übersicht', shortLabel: 'Übersicht' },
    ...FEATURES.map((f) => ({ path: '/' + f.path, icon: f.icon, label: f.title, shortLabel: f.shortTitle })),
    { path: '/schichtcodes', icon: 'clock', label: 'Schichtcodes', shortLabel: 'Codes' },
  ];
}
