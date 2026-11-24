import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ComingSoon } from './coming-soon';

describe('ComingSoon', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ComingSoon],
      providers: [provideRouter([])],
    }).compileComponents();
  });

  it('should show the title and milestone of the given feature', async () => {
    const fixture = TestBed.createComponent(ComingSoon);
    fixture.componentRef.setInput('feature', 'regeln');
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('h1')?.textContent).toContain('Regelprüfung');
    expect(el.querySelector('.badge')?.textContent).toContain('M2');
  });

  it('should render nothing for an unknown feature', async () => {
    const fixture = TestBed.createComponent(ComingSoon);
    fixture.componentRef.setInput('feature', 'gibt-es-nicht');
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')).toBeNull();
  });
});
