'use strict';
const $ = id => document.getElementById(id);
const formulier = $('filter');

async function haal(pad, vraag) {
  const r = await fetch(pad + '?' + new URLSearchParams(vraag));
  if (r.status === 401) { $('app').hidden = true; $('login').hidden = false; throw new Error('Niet ingelogd.'); }
  const data = await r.json();
  if (!r.ok) throw new Error(data.fout);
  return data;
}

// Overal textContent, want namen en chat komen van spelers.
function cel(rij, tekst) { rij.insertCell().textContent = tekst; }

async function zoek() {
  const vraag = Object.fromEntries([...new FormData(formulier)].filter(([, v]) => v));
  $('status').textContent = 'Zoeken…';
  try {
    const [uit, spelers] = await Promise.all([haal('api/zoek', vraag), haal('api/spelers', { tijd: vraag.tijd })]);
    $('app').hidden = false;
    $('wie').textContent = 'Ingelogd als ' + uit.naam;
    if (!uit.chat) document.querySelectorAll('option.chat').forEach(o => o.remove());
    $('regels').replaceChildren();
    for (const r of uit.regels) {
      const rij = $('regels').insertRow();
      if (r.terug) rij.className = 'terug';
      cel(rij, new Date(r.tijd).toLocaleString('nl-NL', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }));
      cel(rij, r.wie);
      cel(rij, r.tekst + (r.terug ? ' (teruggedraaid)' : ''));
      cel(rij, `${r.x} ${r.y} ${r.z}, ${r.wereld}`);
    }
    $('status').textContent = uit.regels.length === 0 ? 'Niets gevonden. Kies een langere tijd of een ander filter.'
      : uit.regels.length >= 200 ? 'De nieuwste 200 resultaten.' : uit.regels.length + (uit.regels.length === 1 ? ' resultaat.' : ' resultaten.');
    toonSpelers(spelers);
  } catch (e) {
    $('status').textContent = e.message || 'De server reageert niet. Probeer het opnieuw.';
  }
}

function toonSpelers(lijst) {
  const meeste = Math.max(1, ...lijst.map(s => s.gebroken));
  $('spelers').replaceChildren(...lijst.map(s => {
    const li = document.createElement('li'), knop = document.createElement('button');
    const balk = document.createElement('progress'), naam = document.createElement('span'), aantal = document.createElement('span');
    knop.type = 'button';
    balk.max = meeste; balk.value = s.gebroken; balk.setAttribute('aria-hidden', 'true');
    naam.textContent = s.wie;
    aantal.textContent = s.gebroken.toLocaleString('nl-NL');
    knop.title = `${s.gebroken} gebroken, ${s.geplaatst} geplaatst, ${s.kisten} keer iets in een kist veranderd, ${s.mobs} mobs gedood`;
    knop.append(balk, naam, aantal);
    knop.onclick = () => { formulier.speler.value = s.wie; zoek(); };
    li.append(knop);
    return li;
  }));
  if (!lijst.length) $('spelers').textContent = 'Nog geen gegevens.';
}

formulier.onsubmit = e => { e.preventDefault(); zoek(); };
zoek();
