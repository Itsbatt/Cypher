(() => {
  const scrollProgress = document.getElementById('scrollProgress');
  const navToggle = document.getElementById('navToggle');
  const navLinks = document.getElementById('navLinks');

  // Scroll progress rail
  const updateScrollRail = () => {
    if (!scrollProgress) return;
    const maxScroll = document.documentElement.scrollHeight - window.innerHeight;
    const pct = maxScroll > 0 ? Math.min(100, Math.max(0, (window.scrollY / maxScroll) * 100)) : 0;
    scrollProgress.style.height = `${pct}%`;
  };
  window.addEventListener('scroll', updateScrollRail, { passive: true });
  updateScrollRail();

  // Mobile nav menu
  if (navToggle && navLinks) {
    navToggle.addEventListener('click', () => {
      const open = navLinks.classList.toggle('is-open');
      navToggle.setAttribute('aria-expanded', String(open));
    });

    navLinks.querySelectorAll('a').forEach((link) => {
      link.addEventListener('click', () => {
        navLinks.classList.remove('is-open');
        navToggle.setAttribute('aria-expanded', 'false');
      });
    });
  }

  // Reveal on scroll
  const revealEls = document.querySelectorAll('.reveal');
  if ('IntersectionObserver' in window) {
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add('is-visible');
            observer.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.12, rootMargin: '0px 0px -30px 0px' }
    );
    revealEls.forEach((el) => observer.observe(el));
  } else {
    revealEls.forEach((el) => el.classList.add('is-visible'));
  }

  // Platform segmented switcher
  const switchBtns = document.querySelectorAll('.platform-switch__btn');
  const panelDesktop = document.getElementById('panel-desktop');
  const panelAndroid = document.getElementById('panel-android');

  switchBtns.forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = btn.dataset.platform;
      switchBtns.forEach((b) => {
        const active = b === btn;
        b.classList.toggle('is-active', active);
        b.setAttribute('aria-selected', String(active));
      });

      if (panelDesktop && panelAndroid) {
        const isDesktop = target === 'desktop';
        panelDesktop.hidden = !isDesktop;
        panelAndroid.hidden = isDesktop;

        const shownPanel = isDesktop ? panelDesktop : panelAndroid;
        shownPanel.classList.add('is-visible');
      }
    });
  });

  // Lightbox
  const lightbox = document.getElementById('lightbox');
  const lightboxImg = document.getElementById('lightboxImg');
  const lightboxCaption = document.getElementById('lightboxCaption');
  const lightboxClose = document.getElementById('lightboxClose');

  const closeLightbox = () => {
    if (!lightbox) return;
    lightbox.hidden = true;
    document.body.style.overflow = '';
  };

  document.querySelectorAll('.shot-card[data-lightbox]').forEach((card) => {
    card.addEventListener('click', () => {
      if (!lightbox || !lightboxImg || !lightboxCaption) return;
      lightboxImg.src = card.dataset.lightbox;
      lightboxImg.alt = card.dataset.caption || '';
      lightboxCaption.textContent = card.dataset.caption || '';
      lightbox.hidden = false;
      document.body.style.overflow = 'hidden';
    });
  });

  if (lightboxClose) {
    lightboxClose.addEventListener('click', closeLightbox);
  }

  if (lightbox) {
    lightbox.addEventListener('click', (e) => {
      if (e.target === lightbox) closeLightbox();
    });
  }

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && lightbox && !lightbox.hidden) {
      closeLightbox();
    }
  });

  // Mouse-reactive specular highlight on Liquid Glass surfaces
  const heroSection = document.getElementById('inicio');
  if (heroSection && window.matchMedia('(pointer: fine)').matches) {
    const glassNodes = heroSection.querySelectorAll('.glass-surface');
    heroSection.addEventListener('pointermove', (e) => {
      glassNodes.forEach((node) => {
        const rect = node.getBoundingClientRect();
        const x = ((e.clientX - rect.left) / rect.width) * 100;
        const y = ((e.clientY - rect.top) / rect.height) * 100;
        node.style.setProperty('--mx', `${x.toFixed(1)}%`);
        node.style.setProperty('--my', `${y.toFixed(1)}%`);
      });
    }, { passive: true });
  }

  // Auto-sync latest Android & Desktop releases from GitHub API
  const CACHE_KEY = 'cypher_latest_releases_v1';
  const CACHE_TTL_MS = 15 * 60 * 1000;

  const normalizeVersion = (tag) => {
    if (!tag) return '';
    return 'v' + tag.replace(/^pc-v?/i, '').replace(/^v/i, '');
  };

  const labelForAsset = (name) => {
    const lower = name.toLowerCase();
    if (lower.includes('universal')) return 'Universal';
    if (lower.includes('arm64')) return 'Recomendado';
    if (lower.includes('armeabi')) return '32-bit (v7a)';
    if (lower.endsWith('.msi')) return 'Instalador';
    if (lower.includes('portable') && lower.endsWith('.zip')) return 'Portable';
    if (lower.includes('sha256')) return 'Verificación';
    return 'Descarga';
  };

  const assetPriority = (name) => {
    const lower = name.toLowerCase();
    if (lower.includes('universal') && lower.endsWith('.apk')) return 1;
    if (lower.includes('arm64') && lower.endsWith('.apk')) return 2;
    if (lower.endsWith('.msi')) return 3;
    if (lower.includes('portable') && lower.endsWith('.zip')) return 4;
    if (lower.includes('armeabi') && lower.endsWith('.apk')) return 5;
    if (lower.includes('sha256')) return 6;
    return 7;
  };

  const renderReleaseFiles = (container, release) => {
    if (!container || !release || !Array.isArray(release.assets) || release.assets.length === 0) return;
    const preferred = release.assets
      .filter((a) => /\.(apk|msi|zip|txt)$/i.test(a.name))
      .sort((a, b) => assetPriority(a.name) - assetPriority(b.name))
      .slice(0, 4);
    if (preferred.length === 0) return;

    container.innerHTML = '';
    preferred.forEach((asset) => {
      const li = document.createElement('li');
      const link = document.createElement('a');
      link.href = asset.browser_download_url;
      link.setAttribute('download', '');

      const code = document.createElement('code');
      code.textContent = asset.name;

      const span = document.createElement('span');
      span.textContent = `${labelForAsset(asset.name)} ↓`;

      link.appendChild(code);
      link.appendChild(span);
      li.appendChild(link);
      container.appendChild(li);
    });
  };

  const findDirectAssetUrl = (release, matchers) => {
    if (!release) return null;
    const assets = Array.isArray(release.assets) ? release.assets : [];
    for (const matcher of matchers) {
      const found = assets.find((a) => a && typeof a.name === 'string' && a.browser_download_url && matcher(a.name.toLowerCase()));
      if (found) return found.browser_download_url;
    }
    return release.html_url || null;
  };

  const applyReleases = ({ android, desktop }) => {
    const androidVer = android ? normalizeVersion(android.tag_name) : null;
    const desktopVer = desktop ? normalizeVersion(desktop.tag_name) : null;

    if (androidVer) {
      document.querySelectorAll('[data-version="android"]').forEach((el) => {
        el.textContent = androidVer;
      });
      const androidDirectUrl = findDirectAssetUrl(android, [
        (name) => name.includes('universal') && name.endsWith('.apk'),
        (name) => name.endsWith('.apk')
      ]);
      if (androidDirectUrl) {
        document.querySelectorAll('[data-release-link="android"]').forEach((el) => {
          el.href = androidDirectUrl;
        });
      }
      renderReleaseFiles(document.querySelector('[data-release-files="android"]'), android);
    }

    if (desktopVer) {
      document.querySelectorAll('[data-version="desktop"]').forEach((el) => {
        el.textContent = desktopVer;
      });
      const desktopDirectUrl = findDirectAssetUrl(desktop, [
        (name) => name.endsWith('.msi'),
        (name) => name.includes('portable') && name.endsWith('.zip'),
        (name) => name.endsWith('.exe') || name.endsWith('.zip')
      ]);
      if (desktopDirectUrl) {
        document.querySelectorAll('[data-release-link="desktop"]').forEach((el) => {
          el.href = desktopDirectUrl;
        });
      }
      renderReleaseFiles(document.querySelector('[data-release-files="desktop"]'), desktop);
    }

    const heroBadge = document.getElementById('heroVersionBadge');
    if (heroBadge && (androidVer || desktopVer)) {
      const aLabel = androidVer || 'v1.7.6';
      const dLabel = desktopVer || 'v1.7.4';
      heroBadge.textContent = `Android ${aLabel} · Windows ${dLabel} · GPL-3.0`;
    }
  };

  const syncLatestReleases = async () => {
    try {
      const cachedRaw = sessionStorage.getItem(CACHE_KEY);
      if (cachedRaw) {
        const cached = JSON.parse(cachedRaw);
        if (cached && Date.now() - cached.ts < CACHE_TTL_MS) {
          applyReleases(cached.data);
          return;
        }
      }

      const res = await fetch('https://api.github.com/repos/Itsbatt/Cypher/releases?per_page=20', {
        headers: { Accept: 'application/vnd.github+json' }
      });
      if (!res.ok) return;

      const releases = await res.json();
      if (!Array.isArray(releases)) return;

      const published = releases.filter((r) => !r.draft && !r.prerelease);
      const android = published.find((r) => /^v?\d+\.\d+/i.test(r.tag_name) && !/^pc-/i.test(r.tag_name)) || null;
      const desktop = published.find((r) => /^pc-v?\d+\.\d+/i.test(r.tag_name)) || null;

      const data = { android, desktop };
      sessionStorage.setItem(CACHE_KEY, JSON.stringify({ ts: Date.now(), data }));
      applyReleases(data);
    } catch {
      // Keep static fallback versions if offline or rate-limited
    }
  };

  syncLatestReleases();
})();
