(function () {
  'use strict';
  const map = L.map('map', { preferCanvas: true, zoomControl: true, maxZoom: 19, zoomSnap: 0.25, zoomDelta: 0.5 });
  const routes = L.layerGroup().addTo(map);
  const tileBackground = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19, updateWhenIdle: true, keepBuffer: 1,
    attribution: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>'
  });
  const Grid = L.GridLayer.extend({ createTile: function (coords) {
    const tile = document.createElement('div');
    tile.className = 'coordinate-tile';
    const location = map.unproject(L.point(coords.x * 256, coords.y * 256), coords.z);
    tile.textContent = location.lat.toFixed(2) + '°, ' + location.lng.toFixed(2) + '°';
    return tile;
  }});
  const grid = new Grid({ updateWhenIdle: true }).addTo(map);
  let bounds = null, fingerprint = '', markers = [], selected = null, accuracy = null, userMoved = false;
  function fit() { if (bounds) map.fitBounds(bounds, { padding: [48, 48], maxZoom: 17 }); }
  function clock(iso) { return iso.slice(11, 16); }
  function readable(iso) { return iso.slice(0, 10) + ' ' + iso.slice(11, 19) + ' ' + iso.slice(23); }
  map.on('dragstart zoomstart', function (e) { if (e.hard !== true && map._loaded && !map._fitting) userMoved = true; });
  const control = L.control({ position: 'topright' });
  control.onAdd = function () {
    const button = L.DomUtil.create('button', 'map-control');
    button.type = 'button'; button.textContent = 'Fit route';
    L.DomEvent.disableClickPropagation(button);
    L.DomEvent.on(button, 'click', function () { userMoved = false; map._fitting = true; fit(); map._fitting = false; });
    return button;
  };
  control.addTo(map);
  map.setView([0, 0], 2);
  const palette = ['#1265b8', '#b24c1d', '#17805d', '#8056b8', '#a82b62', '#66720d'];
  window.setHistory = function (data, tiles) {
    if (tiles) { map.removeLayer(grid); if (!map.hasLayer(tileBackground)) tileBackground.addTo(map); }
    else { map.removeLayer(tileBackground); if (!map.hasLayer(grid)) grid.addTo(map); }
    const key = JSON.stringify(data);
    if (fingerprint === key) return;
    fingerprint = key;
    routes.clearLayers(); markers = []; selected = null;
    if (accuracy) { map.removeLayer(accuracy); accuracy = null; }
    if (!data.length) return;
    const anchor = data[0].lon;
    const multiDay = data[0].day !== data[data.length - 1].day;
    const grouped = new Map(), dayColors = new Map(), coordinates = [];
    data.forEach(function (p, index) {
      const lng = anchor + ((p.lon - anchor + 540) % 360) - 180;
      const position = [p.lat, lng]; coordinates.push(position);
      if (!dayColors.has(p.day)) dayColors.set(p.day, palette[dayColors.size % palette.length]);
      const color = dayColors.get(p.day);
      if (!grouped.has(p.segment)) grouped.set(p.segment, { color: color, points: [], first: null, last: null });
      const group = grouped.get(p.segment);
      group.points.push(position);
      const labelled = { position: position, time: p.time, day: p.day };
      if (!group.first) group.first = labelled;
      group.last = labelled;
      const marker = L.circleMarker(position, { radius: 4, color: color, weight: 1, fillColor: color, fillOpacity: 0.8 });
      const popup = document.createElement('div');
      popup.textContent = readable(p.time) + '\n' + p.lat.toFixed(6) + ', ' + p.lon.toFixed(6) +
        (p.acc === null ? '' : '\nAccuracy: ' + p.acc.toFixed(0) + ' m') +
        (index === 0 ? '\nFirst plotted fix' : index === data.length - 1 ? '\nLast plotted fix' : '');
      marker.bindPopup(popup);
      marker.on('click', function () {
        if (selected) selected.setStyle({ radius: 4, weight: 1 });
        selected = marker; marker.setStyle({ radius: 7, weight: 3 });
        if (accuracy) map.removeLayer(accuracy);
        accuracy = p.acc === null ? null : L.circle(position, { radius: p.acc, weight: 1, color: color, fillOpacity: 0.08 }).addTo(map);
      });
      markers.push(marker);
    });
    grouped.forEach(function (group) {
      if (group.points.length > 1) L.polyline(group.points, { color: group.color, weight: 3, opacity: 0.7 }).addTo(routes);
      // Permanent times where each continuous stretch starts and ends.
      [group.first, group.last].forEach(function (p, i) {
        if (multiDay || !p || (i === 1 && p === group.first)) return;
        L.tooltip({ permanent: true, direction: i === 0 ? 'left' : 'right', className: 'time-label', offset: [i === 0 ? -6 : 6, 0] })
          .setLatLng(p.position).setContent((multiDay ? p.day.slice(5) + ' ' : '') + clock(p.time)).addTo(routes);
      });
    });
    markers.forEach(function (marker) { marker.addTo(routes); });
    // Stays: consecutive fixes within 150 m of the first one for 15 minutes or more.
    // Repeat visits to one place share a label. Multi-day ranges rely on tapping instead,
    // because the same places recur every day and labels would pile up.
    let stay = null;
    const places = [];
    function closeStay() {
      if (multiDay || !stay || Date.parse(stay.last.time) - Date.parse(stay.first.time) < 15 * 60000) return;
      const range = clock(stay.first.time) + '–' + clock(stay.last.time);
      const place = places.find(function (q) { return q.anchor.distanceTo(stay.anchor) <= 150; });
      if (place) place.ranges.push(range); else places.push({ anchor: stay.anchor, ranges: [range] });
    }
    data.forEach(function (p, index) {
      const here = L.latLng(coordinates[index]);
      if (stay && stay.anchor.distanceTo(here) <= 150) { stay.last = p; return; }
      closeStay();
      stay = { anchor: here, first: p, last: p };
    });
    closeStay();
    places.forEach(function (place) {
      L.tooltip({ permanent: true, direction: 'top', className: 'time-label', offset: [0, -6] })
        .setLatLng(place.anchor).setContent(place.ranges.join(', ')).addTo(routes);
    });
    bounds = L.latLngBounds(coordinates);
    userMoved = false; map._fitting = true; fit(); map._fitting = false;
  };
  // The view may be laid out after the data arrives: refit until the user moves the map.
  new ResizeObserver(function () { map.invalidateSize(); if (!userMoved) { map._fitting = true; fit(); map._fitting = false; } }).observe(document.getElementById('map'));
})();
