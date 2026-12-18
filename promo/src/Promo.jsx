import React from 'react';
import {AbsoluteFill, Sequence, Img, staticFile, interpolate, spring, useCurrentFrame, useVideoConfig, Easing} from 'remotion';

const RED = '#E50914';
const BG = '#0b0b0f';
const FONT = `'Noto Sans', 'Noto Sans CJK SC', 'Noto Sans Devanagari', 'Noto Sans Bengali', 'Noto Sans Arabic', Arial, sans-serif`;
const CL = {extrapolateLeft: 'clamp', extrapolateRight: 'clamp'};
const ease = Easing.bezier(0.22, 1, 0.36, 1);

const useU = () => {
  const {width, height} = useVideoConfig();
  return {u: Math.min(width, height) / 1080, vertical: height > width};
};
const appear = (frame, start, dur = 18) => interpolate(frame, [start, start + dur], [0, 1], {...CL, easing: ease});
const rise = (p, u) => ({opacity: p, transform: `translateY(${(1 - p) * 40 * u}px)`});

const Scene = ({children, dur}) => {
  const f = useCurrentFrame();
  const o = interpolate(f, [0, 10, dur - 10, dur], [0, 1, 1, 0], CL);
  return (
    <AbsoluteFill style={{opacity: o, justifyContent: 'center', alignItems: 'center', fontFamily: FONT, color: '#fff'}}>
      {children}
    </AbsoluteFill>
  );
};

const Background = () => {
  const f = useCurrentFrame();
  const x = 50 + 12 * Math.sin(f / 60);
  const y = 40 + 10 * Math.cos(f / 75);
  return <AbsoluteFill style={{background: `radial-gradient(circle at ${x}% ${y}%, rgba(229,9,20,0.30), transparent 55%), ${BG}`}} />;
};

const Logo = ({size, scale = 1}) => (
  <Img src={staticFile('logo.svg')} style={{width: size, height: size, transform: `scale(${scale})`}} />
);

const Name = ({size, style}) => (
  <div style={{fontSize: size, fontWeight: 900, letterSpacing: -0.02 * size, ...style}}>
    IPAndroid<span style={{color: RED}}>TV</span>
  </div>
);

// 0-3 s : accroche
const Hook = () => {
  const f = useCurrentFrame();
  const {u, vertical} = useU();
  const lines = ['Tes listes IPTV.', 'Sur ta TV.', 'Et sur ton téléphone.'];
  return (
    <Scene dur={90}>
      <div style={{textAlign: 'center'}}>
        {lines.map((l, i) => (
          <div key={l} style={{fontSize: (vertical ? 76 : 88) * u, fontWeight: 800, lineHeight: 1.25, color: i === 2 ? RED : '#fff', ...rise(appear(f, 6 + i * 18), u)}}>
            {l}
          </div>
        ))}
      </div>
    </Scene>
  );
};

// 3-7 s : le nom
const Brand = () => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const {u} = useU();
  const s = spring({frame: f - 4, fps, config: {damping: 14}});
  return (
    <Scene dur={120}>
      <Logo size={220 * u} scale={s} />
      <Name size={120 * u} style={{marginTop: 30 * u, ...rise(appear(f, 14), u)}} />
      <div style={{fontSize: 40 * u, opacity: 0.8 * appear(f, 30), marginTop: 12 * u, textAlign: 'center', padding: `0 ${60 * u}px`}}>
        Le lecteur IPTV pour Android TV et téléphone
      </div>
    </Scene>
  );
};

// 7-11 s : Bienvenue dans les 9 langues
const WORDS = ['Welcome', '欢迎', 'स्वागत है', 'Bienvenido', 'مرحبا', 'Bienvenue', 'স্বাগতম', 'Bem-vindo', 'Добро пожаловать'];
const Welcome = () => {
  const f = useCurrentFrame();
  const {u, vertical} = useU();
  const per = 13;
  const last = WORDS.length - 1;
  const i = Math.min(last, Math.floor(f / per));
  const lf = f - i * per;
  const o = i === last ? interpolate(lf, [0, 4], [0, 1], CL) : interpolate(lf, [0, 4, per - 3, per], [0, 1, 1, 0], CL);
  return (
    <Scene dur={120}>
      <div style={{fontSize: (vertical ? 96 : 130) * u, fontWeight: 800, height: (vertical ? 150 : 190) * u, display: 'flex', alignItems: 'center', opacity: o, transform: `translateY(${(1 - o) * 20 * u}px)`}}>
        {WORDS[i]}
      </div>
      <div style={{display: 'flex', gap: 12 * u, marginTop: 30 * u}}>
        {WORDS.map((w, k) => (
          <div key={w} style={{width: 12 * u, height: 12 * u, borderRadius: 99, background: k === i ? RED : 'rgba(255,255,255,0.25)'}} />
        ))}
      </div>
      <div style={{fontSize: 36 * u, opacity: 0.75, marginTop: 30 * u, textAlign: 'center', padding: `0 ${60 * u}px`}}>
        9 langues, ton thème, en quelques secondes
      </div>
    </Scene>
  );
};

// QR décoratif (ne se scanne pas)
const FakeQR = ({size}) => {
  const n = 25;
  const inFinder = (x, y) => [[0, 0], [n - 7, 0], [0, n - 7]].some(([fx, fy]) => x >= fx && x < fx + 7 && y >= fy && y < fy + 7);
  const cells = [];
  for (let y = 0; y < n; y++) {
    for (let x = 0; x < n; x++) {
      if (!inFinder(x, y) && (x * 31 + y * 17 + x * y * 7) % 11 < 5) {
        cells.push(<rect key={x + '-' + y} x={x} y={y} width={1} height={1} />);
      }
    }
  }
  const finder = (x, y) => (
    <g key={'f' + x + '-' + y}>
      <rect x={x} y={y} width={7} height={7} />
      <rect x={x + 1} y={y + 1} width={5} height={5} fill='#fff' />
      <rect x={x + 2} y={y + 2} width={3} height={3} />
    </g>
  );
  return (
    <svg width={size} height={size} viewBox={`-2 -2 ${n + 4} ${n + 4}`} style={{background: '#fff', borderRadius: size * 0.05}}>
      <g fill='#000'>
        {cells}
        {finder(0, 0)}
        {finder(n - 7, 0)}
        {finder(0, n - 7)}
      </g>
    </svg>
  );
};

const Check = ({size, p}) => (
  <svg width={size} height={size} viewBox='0 0 100 100'>
    <circle cx={50} cy={50} r={45} fill='none' stroke={RED} strokeWidth={6} />
    <path d='M30 52 L45 66 L72 38' fill='none' stroke={RED} strokeWidth={8} strokeLinecap='round' strokeLinejoin='round' pathLength={1} strokeDasharray={1} strokeDashoffset={1 - p} />
  </svg>
);

// 11-16 s : appairage TV + téléphone
const Pair = () => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const {u, vertical} = useU();
  const tvIn = spring({frame: f - 2, fps, config: {damping: 200}});
  const phIn = spring({frame: f - 40, fps, config: {damping: 16}});
  const qr = appear(f, 14);
  const code = appear(f, 26);
  const chk = appear(f, 62, 20);
  const press = 1 - 0.06 * interpolate(f, [104, 109, 115], [0, 1, 0], CL);
  const label = {fontSize: 22 * u, opacity: 0.7, marginBottom: 12 * u};

  const tv = (
    <div style={{width: (vertical ? 940 : 1040) * u, boxSizing: 'border-box', background: '#141418', border: `${3 * u}px solid #2a2a30`, borderRadius: 28 * u, padding: `${36 * u}px ${40 * u}px`, boxShadow: '0 30px 80px rgba(0,0,0,0.5)', display: 'flex', flexDirection: 'column', alignItems: 'center', opacity: tvIn, transform: `scale(${0.9 + 0.1 * tvIn})`}}>
      <div style={{fontSize: 38 * u, fontWeight: 800}}>Choisis comment te connecter</div>
      <div style={{marginTop: 18 * u, display: 'flex', borderRadius: 999, background: '#26262c', padding: 6 * u, fontSize: 24 * u}}>
        <div style={{background: '#fff', color: '#111', borderRadius: 999, padding: `${10 * u}px ${24 * u}px`, fontWeight: 700}}>Utiliser mon téléphone</div>
        <div style={{padding: `${10 * u}px ${24 * u}px`, opacity: 0.7}}>Utiliser la télécommande</div>
      </div>
      <div style={{display: 'flex', gap: 50 * u, marginTop: 30 * u, alignItems: 'center'}}>
        <div style={{display: 'flex', flexDirection: 'column', alignItems: 'center', opacity: qr}}>
          <div style={label}>Étape 1 : scanne le QR code</div>
          <FakeQR size={210 * u} />
        </div>
        <div style={{display: 'flex', flexDirection: 'column', alignItems: 'center', opacity: code}}>
          <div style={label}>Étape 2 : vérifie le code</div>
          <div style={{fontSize: 64 * u, fontWeight: 900, letterSpacing: 6 * u, border: `${2 * u}px solid #3a3a42`, borderRadius: 16 * u, padding: `${18 * u}px ${28 * u}px`}}>ABC-DEF</div>
        </div>
      </div>
    </div>
  );

  const phone = (
    <div style={{width: 330 * u, height: 660 * u, boxSizing: 'border-box', background: '#fff', color: '#111', borderRadius: 48 * u, border: `${10 * u}px solid #222`, padding: `${32 * u}px ${24 * u}px ${26 * u}px`, display: 'flex', flexDirection: 'column', alignItems: 'center', boxShadow: '0 30px 80px rgba(0,0,0,0.5)', opacity: phIn, transform: vertical ? `translateY(${(1 - phIn) * 200 * u}px)` : `translateX(${(1 - phIn) * 300 * u}px)`}}>
      <div style={{fontSize: 24 * u, fontWeight: 900, color: RED, alignSelf: 'flex-start'}}>IPAndroidTV</div>
      <div style={{marginTop: 24 * u}}><Check size={96 * u} p={chk} /></div>
      <div style={{fontSize: 26 * u, fontWeight: 800, marginTop: 12 * u}}>Connecté à ta TV</div>
      <div style={{fontSize: 18 * u, color: '#666', marginTop: 4 * u}}>Code ABC-DEF</div>
      <div style={{display: 'flex', gap: 6 * u, marginTop: 18 * u, fontSize: 16 * u, width: '100%'}}>
        {['Xtream', 'M3U', 'Fichier'].map((t, i) => (
          <div key={t} style={{flex: 1, textAlign: 'center', padding: `${8 * u}px 0`, borderBottom: `${3 * u}px solid ${i === 0 ? RED : '#ddd'}`, fontWeight: i === 0 ? 800 : 500}}>{t}</div>
        ))}
      </div>
      {['Serveur', 'Identifiant', 'Mot de passe'].map((t) => (
        <div key={t} style={{width: '100%', boxSizing: 'border-box', marginTop: 10 * u, border: `${2 * u}px solid #ddd`, borderRadius: 10 * u, padding: `${9 * u}px ${12 * u}px`, fontSize: 16 * u, color: '#999'}}>{t}</div>
      ))}
      <div style={{width: '100%', marginTop: 'auto', background: RED, color: '#fff', borderRadius: 12 * u, padding: `${15 * u}px 0`, textAlign: 'center', fontSize: 20 * u, fontWeight: 800, transform: `scale(${press})`}}>Envoyer à la TV</div>
    </div>
  );

  return (
    <Scene dur={150}>
      <div style={{display: 'flex', flexDirection: vertical ? 'column' : 'row', alignItems: 'center', gap: 60 * u}}>
        {tv}
        {phone}
      </div>
      <div style={{fontSize: 38 * u, fontWeight: 700, marginTop: 36 * u, textAlign: 'center', padding: `0 ${60 * u}px`, opacity: appear(f, 70)}}>
        Connecte ta TV depuis ton téléphone.
        <div style={{opacity: 0.65, fontWeight: 500}}>Ou avec la télécommande.</div>
      </div>
    </Scene>
  );
};

// 16-20 s : fonctions
const FEATURES = [
  ['Xtream Codes', 'Serveur, identifiant, mot de passe'],
  ['Listes M3U', 'Par lien ou par fichier'],
  ['Lecteur intégré', 'Reprends là où tu t’étais arrêté'],
  ['TV + téléphone', 'Une seule app pour les deux'],
];
const Features = () => {
  const f = useCurrentFrame();
  const {u, vertical} = useU();
  return (
    <Scene dur={120}>
      <div style={{fontSize: 64 * u, fontWeight: 900, marginBottom: 40 * u, ...rise(appear(f, 4), u)}}>Tout ce qu’il te faut</div>
      <div style={{display: 'flex', flexWrap: 'wrap', justifyContent: 'center', gap: 28 * u, width: (vertical ? 900 : 1500) * u}}>
        {FEATURES.map(([t, s], i) => (
          <div key={t} style={{width: (vertical ? 900 : 700) * u, boxSizing: 'border-box', background: 'rgba(255,255,255,0.06)', border: `${2 * u}px solid rgba(255,255,255,0.1)`, borderLeft: `${8 * u}px solid ${RED}`, borderRadius: 20 * u, padding: `${30 * u}px ${36 * u}px`, ...rise(appear(f, 14 + i * 8), u)}}>
            <div style={{fontSize: 44 * u, fontWeight: 800}}>{t}</div>
            <div style={{fontSize: 28 * u, opacity: 0.7, marginTop: 8 * u}}>{s}</div>
          </div>
        ))}
      </div>
    </Scene>
  );
};

// 20-24 s : fin
const End = () => {
  const f = useCurrentFrame();
  const {fps} = useVideoConfig();
  const {u} = useU();
  const s = spring({frame: f, fps, config: {damping: 14}});
  const pulse = 1 + 0.03 * Math.sin(Math.max(0, f - 40) / 6);
  return (
    <Scene dur={120}>
      <Logo size={170 * u} scale={s} />
      <Name size={96 * u} style={{marginTop: 24 * u, ...rise(appear(f, 8), u)}} />
      <div style={{marginTop: 36 * u, background: RED, borderRadius: 999, padding: `${22 * u}px ${48 * u}px`, fontSize: 40 * u, fontWeight: 800, opacity: appear(f, 20), transform: `scale(${pulse})`}}>
        Télécharge l’APK sur GitHub
      </div>
      <div style={{marginTop: 24 * u, fontSize: 30 * u, opacity: 0.8 * appear(f, 30)}}>github.com/eyemanee/IPAndroidTV</div>
      <div style={{position: 'absolute', bottom: 50 * u, fontSize: 22 * u, opacity: 0.55 * appear(f, 36)}}>Uniquement pour des contenus légaux.</div>
    </Scene>
  );
};

export const Promo = () => (
  <AbsoluteFill style={{backgroundColor: BG}}>
    <Background />
    <Sequence durationInFrames={90}><Hook /></Sequence>
    <Sequence from={90} durationInFrames={120}><Brand /></Sequence>
    <Sequence from={210} durationInFrames={120}><Welcome /></Sequence>
    <Sequence from={330} durationInFrames={150}><Pair /></Sequence>
    <Sequence from={480} durationInFrames={120}><Features /></Sequence>
    <Sequence from={600} durationInFrames={120}><End /></Sequence>
  </AbsoluteFill>
);
