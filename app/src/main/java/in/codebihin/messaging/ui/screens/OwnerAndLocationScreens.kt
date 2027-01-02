package `in`.codebihin.messaging.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.FirebaseFirestore
import `in`.codebihin.messaging.data.*
import `in`.codebihin.messaging.ui.components.EmptyPlaceholder
import `in`.codebihin.messaging.ui.components.OwnerIdentity
import `in`.codebihin.messaging.ui.components.OwnerNameWithBadge
import `in`.codebihin.messaging.ui.components.SimpleBackTopBar
import `in`.codebihin.messaging.ui.components.VerifiedUsersCache
import `in`.codebihin.messaging.ui.components.formatTimestamp
import `in`.codebihin.messaging.ui.theme.CodeBihinColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.*

private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return r * 2 * atan2(sqrt(a), sqrt(1 - a))
}

private fun formatDist(km: Double): String {
    val meters = (km * 1000.0).roundToInt()
    return if (meters < 1000) "$meters m"
    else "${NumberFormat.getIntegerInstance(Locale.US).format(meters)} m (${String.format(Locale.US, "%.2f", km)} km)"
}

private fun formatEta(km: Double, speedKmh: Double): String {
    val mins = ((km / speedKmh) * 60.0).roundToInt().coerceAtLeast(1)
    return if (mins < 60) "${mins}m" else "${mins / 60}h ${mins % 60}m"
}

private data class TrackedMapUser(
    val uid: String,
    val name: String,
    val lat: Double?,
    val lon: Double?,
    val updatedAtMs: Long,
    val source: String,
    val isSharedRule: Boolean
)

private val GOOGLE_MAP_HTML = """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no"/>
<meta name="referrer" content="no-referrer"/>
<style>
  *{box-sizing:border-box;-webkit-tap-highlight-color:transparent;}
  html,body,#map{margin:0;padding:0;width:100%;height:100%;background:#e5e7eb;font-family:-apple-system,Roboto,sans-serif;overflow:hidden;touch-action:none;user-select:none;}
  #map{position:relative;}
  #tiles,#overlay,#markers{position:absolute;inset:0;width:100%;height:100%;overflow:hidden;}
  #tiles img{position:absolute;width:256px;height:256px;pointer-events:none;border:0;margin:0;padding:0;}
  #overlay{pointer-events:none;}
  .cb-marker{position:absolute;transform:translate(-50%,-50%);cursor:pointer;z-index:10;}
  .cb-dot-blue{width:20px;height:20px;border-radius:50%;background:#1a73e8;border:3px solid #fff;box-shadow:0 0 0 6px rgba(26,115,232,0.28),0 2px 6px rgba(0,0,0,0.35);animation:cbPulse 2s infinite;}
  .cb-dot-red{width:20px;height:20px;border-radius:50%;background:#ea4335;border:3px solid #fff;box-shadow:0 0 0 5px rgba(234,67,53,0.25),0 2px 6px rgba(0,0,0,0.35);}
  @keyframes cbPulse{0%{box-shadow:0 0 0 0 rgba(26,115,232,0.55),0 2px 6px rgba(0,0,0,0.35);}70%{box-shadow:0 0 0 13px rgba(26,115,232,0),0 2px 6px rgba(0,0,0,0.35);}100%{box-shadow:0 0 0 0 rgba(26,115,232,0),0 2px 6px rgba(0,0,0,0.35);}}
  .cb-pin-tag{position:absolute;left:50%;bottom:22px;transform:translateX(-50%);background:rgba(15,23,42,0.88);color:#fff;font-size:10px;font-weight:700;padding:2px 6px;border-radius:6px;white-space:nowrap;pointer-events:none;box-shadow:0 1px 4px rgba(0,0,0,0.3);}
  .cb-ride-label{position:absolute;transform:translate(-50%,-50%);background:#0b4447;color:#5eead4;font-weight:700;font-size:11px;padding:3px 9px;border-radius:999px;border:1.5px solid #fff;box-shadow:0 2px 8px rgba(0,0,0,0.3);white-space:nowrap;z-index:15;pointer-events:none;}
  #popup{position:absolute;z-index:25;display:none;background:#fff;color:#0f172a;padding:8px 11px;border-radius:10px;box-shadow:0 4px 16px rgba(0,0,0,0.24);font-size:12px;line-height:1.38;max-width:220px;transform:translate(-50%,calc(-100% - 18px));pointer-events:auto;}
  #popup:after{content:'';position:absolute;left:50%;bottom:-6px;transform:translateX(-50%);border:6px solid transparent;border-bottom:0;border-top-color:#fff;}
  #zoom-ctrls{position:absolute;right:10px;bottom:22px;z-index:20;display:flex;flex-direction:column;gap:6px;}
  .zbtn{width:34px;height:34px;border-radius:10px;border:0;background:rgba(255,255,255,0.95);color:#0f172a;font-size:20px;font-weight:700;box-shadow:0 2px 8px rgba(0,0,0,0.22);display:flex;align-items:center;justify-content:center;padding:0;line-height:1;}
  .zbtn:active{background:#e2e8f0;}
  #attr{position:absolute;left:6px;bottom:4px;z-index:18;background:rgba(255,255,255,0.82);color:#334155;font-size:9px;padding:1px 5px;border-radius:4px;pointer-events:none;}
</style>
</head>
<body>
<div id="map">
  <div id="tiles"></div>
  <svg id="overlay"></svg>
  <div id="markers"></div>
  <div id="popup"></div>
  <div id="zoom-ctrls">
    <button class="zbtn" type="button" onclick="zoomBy(1)">+</button>
    <button class="zbtn" type="button" onclick="zoomBy(-1)">&#8722;</button>
  </div>
  <div id="attr">Google Maps</div>
</div>
<script>
(function(){
  var mapEl = document.getElementById('map');
  var tilesEl = document.getElementById('tiles');
  var overlayEl = document.getElementById('overlay');
  var markersEl = document.getElementById('markers');
  var popupEl = document.getElementById('popup');

  var centerLat = 22.5726, centerLon = 88.3639, zoom = 5;
  var activeStyle = 'street';
  var meData = null, usersData = [], rideState = null, fittedOnce = false, popupTarget = null;

  function lyrsFor(style) {
    if (style === 'sat') return 'y';
    if (style === 'terrain') return 'p';
    return 'm';
  }
  function clampLat(lat) { return Math.max(-85.0511, Math.min(85.0511, lat)); }
  function normLon(lon) { var x = lon; while (x > 180) x -= 360; while (x < -180) x += 360; return x; }
  function lngToX(lon, z) { return (lon + 180) / 360 * 256 * Math.pow(2, z); }
  function latToY(lat, z) {
    var rad = clampLat(lat) * Math.PI / 180;
    return (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2 * 256 * Math.pow(2, z);
  }
  function xToLng(x, z) { return x / (256 * Math.pow(2, z)) * 360 - 180; }
  function yToLat(y, z) {
    var n = Math.PI - 2 * Math.PI * y / (256 * Math.pow(2, z));
    return 180 / Math.PI * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n)));
  }
  function latLonToScreen(lat, lon) {
    var w = mapEl.clientWidth || 360, h = mapEl.clientHeight || 320;
    return {
      x: (lngToX(lon, zoom) - lngToX(centerLon, zoom)) + w / 2,
      y: (latToY(lat, zoom) - latToY(centerLat, zoom)) + h / 2
    };
  }
  function esc(s) {
    return String(s || '').replace(/[&<>"']/g, function(c) {
      return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c];
    });
  }

  function tileUrl(tx, ty, z, sIdx) {
    var s = ((sIdx % 4) + 4) % 4;
    return 'https://mt' + s + '.google.com/vt/lyrs=' + lyrsFor(activeStyle) + '&hl=en&x=' + tx + '&y=' + ty + '&z=' + z;
  }

  function renderTiles() {
    var w = mapEl.clientWidth || 360, h = mapEl.clientHeight || 320;
    var n = Math.pow(2, zoom);
    var cx = lngToX(centerLon, zoom), cy = latToY(centerLat, zoom);
    var x0 = cx - w / 2, y0 = cy - h / 2;
    var minTx = Math.floor(x0 / 256), maxTx = Math.floor((x0 + w) / 256);
    var minTy = Math.max(0, Math.floor(y0 / 256)), maxTy = Math.min(n - 1, Math.floor((y0 + h) / 256));
    var frag = document.createDocumentFragment();
    for (var ty = minTy; ty <= maxTy; ty++) {
      for (var tx = minTx; tx <= maxTx; tx++) {
        var wx = ((tx % n) + n) % n;
        var img = document.createElement('img');
        var host = (wx + ty) & 3;
        img.src = tileUrl(wx, ty, zoom, host);
        img.style.left = Math.round(tx * 256 - x0) + 'px';
        img.style.top = Math.round(ty * 256 - y0) + 'px';
        img.dataset.retried = '0';
        img.dataset.wx = wx; img.dataset.ty = ty; img.dataset.z = zoom; img.dataset.h = host;
        img.onerror = function() {
          if (this.dataset.retried === '0') {
            this.dataset.retried = '1';
            var nh = (parseInt(this.dataset.h, 10) + 1) & 3;
            this.src = tileUrl(this.dataset.wx, this.dataset.ty, parseInt(this.dataset.z, 10), nh);
          }
        };
        frag.appendChild(img);
      }
    }
    tilesEl.innerHTML = '';
    tilesEl.appendChild(frag);
  }

  function renderPopup() {
    if (!popupTarget) { popupEl.style.display = 'none'; return; }
    var p = latLonToScreen(popupTarget.lat, popupTarget.lon);
    popupEl.style.left = p.x + 'px';
    popupEl.style.top = p.y + 'px';
    popupEl.innerHTML = popupTarget.html;
    popupEl.style.display = 'block';
  }

  function renderMarkers() {
    var w = mapEl.clientWidth || 360, h = mapEl.clientHeight || 320;
    overlayEl.setAttribute('viewBox', '0 0 ' + w + ' ' + h);
    overlayEl.innerHTML = '';
    markersEl.innerHTML = '';

    if (rideState && rideState.me && rideState.tgt) {
      var p1 = latLonToScreen(rideState.me.lat, rideState.me.lon);
      var p2 = latLonToScreen(rideState.tgt.lat, rideState.tgt.lon);
      var line = document.createElementNS('http://www.w3.org/2000/svg', 'line');
      line.setAttribute('x1', p1.x); line.setAttribute('y1', p1.y);
      line.setAttribute('x2', p2.x); line.setAttribute('y2', p2.y);
      line.setAttribute('stroke', '#1a73e8'); line.setAttribute('stroke-width', '5');
      line.setAttribute('stroke-dasharray', '10,8'); line.setAttribute('stroke-linecap', 'round');
      overlayEl.appendChild(line);
      var lbl = document.createElement('div');
      lbl.className = 'cb-ride-label';
      lbl.style.left = ((p1.x + p2.x) / 2) + 'px';
      lbl.style.top = ((p1.y + p2.y) / 2) + 'px';
      lbl.textContent = '\uD83C\uDFC1 ' + (rideState.label || '');
      markersEl.appendChild(lbl);
    }

    if (meData && typeof meData.lat === 'number' && typeof meData.lon === 'number') {
      var pm = latLonToScreen(meData.lat, meData.lon);
      var dm = document.createElement('div');
      dm.className = 'cb-marker';
      dm.style.left = pm.x + 'px'; dm.style.top = pm.y + 'px';
      dm.innerHTML = '<div class="cb-dot-blue"></div><div class="cb-pin-tag" style="background:#1a73e8">You</div>';
      dm.onclick = function(ev) {
        ev.stopPropagation();
        popupTarget = {
          uid: '__me__', lat: meData.lat, lon: meData.lon,
          html: '<b style="color:#1a73e8">&#9679; My Location (You)</b><br/>' + meData.lat.toFixed(5) + ', ' + meData.lon.toFixed(5)
        };
        renderPopup();
      };
      markersEl.appendChild(dm);
    }

    usersData.forEach(function(u) {
      if (typeof u.lat !== 'number' || typeof u.lon !== 'number') return;
      var pu = latLonToScreen(u.lat, u.lon);
      var du = document.createElement('div');
      du.className = 'cb-marker';
      du.style.left = pu.x + 'px'; du.style.top = pu.y + 'px';
      var shortName = String(u.name || 'User').slice(0, 14);
      du.innerHTML = '<div class="cb-dot-red"></div><div class="cb-pin-tag">' + esc(shortName) + '</div>';
      du.onclick = function(ev) {
        ev.stopPropagation();
        var badge = u.isOwner ? ' <span style="color:#f59e0b">&#9733;</span>' : (u.verified ? ' <span style="color:#1d9bf0">&#10003;</span>' : '');
        var distHtml = u.dist ? '<br/><b style="color:#0b4447">' + esc(u.dist) + ' away</b>' : '';
        popupTarget = {
          uid: u.uid, lat: u.lat, lon: u.lon,
          html: '<b style="color:#ea4335">&#9679; ' + esc(u.name) + badge + '</b>' + distHtml + '<br/>' + u.lat.toFixed(5) + ', ' + u.lon.toFixed(5)
        };
        renderPopup();
      };
      markersEl.appendChild(du);
    });
    renderPopup();
  }

  function render() { renderTiles(); renderMarkers(); }

  function fitPoints(pts, maxZ) {
    if (!pts || !pts.length) return;
    if (pts.length === 1) {
      centerLat = clampLat(pts[0][0]); centerLon = normLon(pts[0][1]); zoom = Math.min(maxZ || 16, 15);
      render(); return;
    }
    var minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
    pts.forEach(function(p) {
      if (p[0] < minLat) minLat = p[0]; if (p[0] > maxLat) maxLat = p[0];
      if (p[1] < minLon) minLon = p[1]; if (p[1] > maxLon) maxLon = p[1];
    });
    centerLat = clampLat((minLat + maxLat) / 2);
    centerLon = normLon((minLon + maxLon) / 2);
    var w = Math.max(200, (mapEl.clientWidth || 360) - 96);
    var h = Math.max(160, (mapEl.clientHeight || 320) - 96);
    var best = 3;
    for (var z = Math.min(maxZ || 16, 18); z >= 3; z--) {
      var dx = Math.abs(lngToX(maxLon, z) - lngToX(minLon, z));
      var dy = Math.abs(latToY(minLat, z) - latToY(maxLat, z));
      if (dx <= w && dy <= h) { best = z; break; }
    }
    zoom = best;
    render();
  }

  window.zoomBy = function(dz) {
    zoom = Math.max(3, Math.min(19, zoom + dz));
    render();
  };

  // Drag / pinch-zoom / double-tap interaction
  var dragging = false, lastX = 0, lastY = 0, pinchDist = 0, lastTap = 0;
  function dist2(t1, t2) {
    var dx = t1.clientX - t2.clientX, dy = t1.clientY - t2.clientY;
    return Math.sqrt(dx * dx + dy * dy);
  }
  mapEl.addEventListener('click', function() { popupTarget = null; renderPopup(); });
  mapEl.addEventListener('touchstart', function(e) {
    if (e.target && e.target.classList && e.target.classList.contains('zbtn')) return;
    if (e.touches.length === 1) {
      dragging = true; lastX = e.touches[0].clientX; lastY = e.touches[0].clientY;
      var now = Date.now();
      if (now - lastTap < 280) { zoomBy(1); }
      lastTap = now;
    } else if (e.touches.length === 2) {
      dragging = false; pinchDist = dist2(e.touches[0], e.touches[1]);
    }
  }, { passive: true });
  mapEl.addEventListener('touchmove', function(e) {
    if (dragging && e.touches.length === 1) {
      var dx = e.touches[0].clientX - lastX, dy = e.touches[0].clientY - lastY;
      lastX = e.touches[0].clientX; lastY = e.touches[0].clientY;
      centerLon = normLon(xToLng(lngToX(centerLon, zoom) - dx, zoom));
      centerLat = clampLat(yToLat(latToY(centerLat, zoom) - dy, zoom));
      render();
    } else if (e.touches.length === 2) {
      var d = dist2(e.touches[0], e.touches[1]);
      if (pinchDist > 0 && d / pinchDist > 1.32) { pinchDist = d; zoomBy(1); }
      else if (pinchDist > 0 && d / pinchDist < 0.74) { pinchDist = d; zoomBy(-1); }
    }
  }, { passive: true });
  mapEl.addEventListener('touchend', function() { dragging = false; pinchDist = 0; }, { passive: true });

  window.cbSetStyle = function(style) { activeStyle = style || 'street'; render(); };
  window.cbInvalidate = function() { setTimeout(render, 120); setTimeout(render, 380); };
  window.cbUpdateMap = function(meJson, usersJson, forceFit) {
    meData = meJson && meJson !== 'null' ? JSON.parse(meJson) : null;
    usersData = usersJson ? JSON.parse(usersJson) : [];
    var pts = [];
    if (meData && typeof meData.lat === 'number' && typeof meData.lon === 'number') pts.push([meData.lat, meData.lon]);
    usersData.forEach(function(u) { if (typeof u.lat === 'number' && typeof u.lon === 'number') pts.push([u.lat, u.lon]); });
    if (pts.length && (!fittedOnce || forceFit)) { fittedOnce = true; fitPoints(pts, 16); }
    else { renderMarkers(); }
  };
  window.cbSetRideTarget = function(meJson, targetJson, distLabel) {
    var me = meJson && meJson !== 'null' ? JSON.parse(meJson) : null;
    var tgt = targetJson && targetJson !== 'null' ? JSON.parse(targetJson) : null;
    if (!me || !tgt) { rideState = null; renderMarkers(); return; }
    rideState = { me: me, tgt: tgt, label: distLabel || '' };
    fitPoints([[me.lat, me.lon], [tgt.lat, tgt.lon]], 17);
  };
  window.cbClearRide = function() { rideState = null; renderMarkers(); };
  window.cbFocusUser = function(uid, lat, lon) {
    centerLat = clampLat(lat); centerLon = normLon(lon); zoom = 16;
    var u = usersData.filter(function(it){ return it.uid === uid; })[0];
    if (u) {
      var badge = u.isOwner ? ' <span style="color:#f59e0b">&#9733;</span>' : (u.verified ? ' <span style="color:#1d9bf0">&#10003;</span>' : '');
      var distHtml = u.dist ? '<br/><b style="color:#0b4447">' + esc(u.dist) + ' away</b>' : '';
      popupTarget = { uid: uid, lat: lat, lon: lon, html: '<b style="color:#ea4335">&#9679; ' + esc(u.name) + badge + '</b>' + distHtml + '<br/>' + lat.toFixed(5) + ', ' + lon.toFixed(5) };
    }
    render();
  };
  window.cbFocusMe = function(lat, lon) {
    centerLat = clampLat(lat); centerLon = normLon(lon); zoom = 16;
    popupTarget = { uid: '__me__', lat: lat, lon: lon, html: '<b style="color:#1a73e8">&#9679; My Location (You)</b><br/>' + lat.toFixed(5) + ', ' + lon.toFixed(5) };
    render();
  };

  render();
  setTimeout(render, 260);
  setTimeout(render, 700);
})();
</script>
</body>
</html>
""".trimIndent()

/**
 * In-app interactive Live Map showing:
 *  - Blue pulsing marker (#2563EB): My Location (this phone's live GPS fix)
 *  - Red marker (#DC2626): Tracked / Shared user locations
 *  - Reliable CartoDB Voyager + Esri fallback tiles (never blocked OSM!)
 *  - Start Ride live tracking mode showing exact live distance in meters + polyline + ETA
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SharedLocationsScreen(
    myUid: String,
    isOwner: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var rules by remember { mutableStateOf<List<OwnerUpdatesApi.LocationShareRule>>(emptyList()) }
    var locs by remember { mutableStateOf<List<SupabaseHelper.LiveLocationPoint>>(emptyList()) }
    var myLat by remember { mutableStateOf<Double?>(null) }
    var myLon by remember { mutableStateOf<Double?>(null) }
    var loading by remember { mutableStateOf(true) }
    var ownerShowAll by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var mapReady by remember { mutableStateOf(false) }
    var mapLoadError by remember { mutableStateOf(false) }
    var mapStyle by remember { mutableStateOf("street") }
    var mapExpanded by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }

    // Live Ride tracking state
    var rideTargetUid by remember { mutableStateOf<String?>(null) }
    var rideStartMeters by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(myUid, isOwner, rideTargetUid) {
        while (true) {
            runCatching {
                val me = LocationTrackerHelper.getBestLocation(context)
                if (me != null) { myLat = me.latitude; myLon = me.longitude }
            }
            runCatching {
                val allRules = OwnerUpdatesApi.fetchLocationShares()
                rules = allRules.filter { isOwner || it.viewerScope == "ALL" || it.viewerUid == myUid }
                locs = OwnerUpdatesApi.fetchAllActiveLocations()
            }
            loading = false
            delay(if (rideTargetUid != null) 3_500L else 8_000L)
        }
    }

    // Best live location per user (prefer internal_map)
    val bestLocByUid = remember(locs) {
        val map = mutableMapOf<String, SupabaseHelper.LiveLocationPoint>()
        locs.forEach { p ->
            val prev = map[p.userId]
            val isInt = p.roomId == "internal_map"
            val prevInt = prev?.roomId == "internal_map"
            if (prev == null || (isInt && !prevInt) || (isInt == prevInt && p.updatedAtMs > prev.updatedAtMs)) {
                map[p.userId] = p
            }
        }
        map
    }

    // Strictly show ONLY users sharing location (Owner sees all active with toggle)
    val trackedUsers = remember(rules, bestLocByUid, isOwner, ownerShowAll, myUid) {
        val out = LinkedHashMap<String, TrackedMapUser>()
        rules.forEach { r ->
            val pt = bestLocByUid[r.subjectUid]
            if (r.subjectUid != myUid && pt != null) {
                out[r.subjectUid] = TrackedMapUser(
                    uid = r.subjectUid,
                    name = r.subjectName.ifBlank { pt.displayName.ifBlank { r.subjectUid } },
                    lat = pt.latitude,
                    lon = pt.longitude,
                    updatedAtMs = pt.updatedAtMs,
                    source = if (pt.roomId == "internal_map") "Shared • GPS" else "Shared",
                    isSharedRule = true
                )
            }
        }
        if (isOwner && ownerShowAll) {
            bestLocByUid.values.forEach { pt ->
                if (pt.userId != myUid && !out.containsKey(pt.userId)) {
                    out[pt.userId] = TrackedMapUser(
                        uid = pt.userId,
                        name = pt.displayName.ifBlank { pt.userId },
                        lat = pt.latitude,
                        lon = pt.longitude,
                        updatedAtMs = pt.updatedAtMs,
                        source = if (pt.roomId == "internal_map") "Owner Live Track" else "Chat Pin",
                        isSharedRule = false
                    )
                }
            }
        }
        out.values.toList()
    }

    val rideTarget = remember(trackedUsers, rideTargetUid) {
        trackedUsers.firstOrNull { it.uid == rideTargetUid && it.lat != null && it.lon != null }
    }

    fun pushToMap(forceFit: Boolean = false) {
        val wv = webViewRef ?: return
        if (!mapReady) return
        val meJson = if (myLat != null && myLon != null) {
            JSONObject().put("lat", myLat).put("lon", myLon).toString()
        } else "null"
        val arr = JSONArray()
        trackedUsers.forEach { u ->
            if (u.lat != null && u.lon != null) {
                val dist = if (myLat != null && myLon != null) {
                    formatDist(haversineKm(myLat!!, myLon!!, u.lat, u.lon))
                } else ""
                arr.put(
                    JSONObject()
                        .put("uid", u.uid)
                        .put("name", u.name)
                        .put("lat", u.lat)
                        .put("lon", u.lon)
                        .put("dist", dist)
                        .put("isOwner", OwnerIdentity.isOwner(uid = u.uid))
                        .put("verified", VerifiedUsersCache.isVerified(u.uid))
                )
            }
        }
        wv.evaluateJavascript("window.cbUpdateMap(${JSONObject.quote(meJson)}, ${JSONObject.quote(arr.toString())}, $forceFit);", null)
        if (rideTarget != null && myLat != null && myLon != null && rideTarget.lat != null && rideTarget.lon != null) {
            val km = haversineKm(myLat!!, myLon!!, rideTarget.lat, rideTarget.lon)
            val m = (km * 1000.0).roundToInt()
            if (rideStartMeters == null) rideStartMeters = m
            val tgtJson = JSONObject().put("lat", rideTarget.lat).put("lon", rideTarget.lon).toString()
            val lbl = if (m < 1000) "$m m" else "${String.format(Locale.US, "%.2f", km)} km"
            wv.evaluateJavascript("window.cbSetRideTarget(${JSONObject.quote(meJson)}, ${JSONObject.quote(tgtJson)}, ${JSONObject.quote(lbl)});", null)
        } else {
            wv.evaluateJavascript("window.cbClearRide();", null)
        }
    }

    LaunchedEffect(mapReady, myLat, myLon, trackedUsers, rideTargetUid) {
        if (mapReady) pushToMap(false)
    }

    LaunchedEffect(mapExpanded, mapReady) {
        if (mapReady) webViewRef?.evaluateJavascript("window.cbInvalidate();", null)
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            SimpleBackTopBar(
                title = if (isOwner && ownerShowAll) "Live User Map (Owner)" else "Live Shared Locations",
                subtitle = "Blue = You • Red = Shared Live Users",
                onBack = onBack,
                actions = {
                    if (myLat != null && myLon != null) {
                        IconButton(onClick = {
                            webViewRef?.evaluateJavascript("window.cbFocusMe($myLat, $myLon);", null)
                        }) {
                            Icon(Icons.Filled.MyLocation, "Center on me", tint = Color(0xFF2563EB))
                        }
                    }
                    IconButton(onClick = { pushToMap(true) }) {
                        Icon(Icons.Filled.ZoomOutMap, "Fit all markers", tint = Color(0xFF0B4447))
                    }
                    IconButton(onClick = {
                        mapReady = false
                        mapLoadError = false
                        reloadKey++
                    }) {
                        Icon(Icons.Filled.Refresh, "Reload map", tint = Color(0xFF0B4447))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Legend + style & owner toggle bar
            Surface(color = Color(0xFFF8FAFC), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF2563EB)))
                                Text("You", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF1E40AF))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFDC2626)))
                                Text("Shared (${trackedUsers.size})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF991B1B))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (isOwner) {
                                FilterChip(
                                    selected = ownerShowAll,
                                    onClick = { ownerShowAll = true },
                                    label = { Text("All", style = MaterialTheme.typography.labelSmall) }
                                )
                                FilterChip(
                                    selected = !ownerShowAll,
                                    onClick = { ownerShowAll = false },
                                    label = { Text("Shared", style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                            IconButton(
                                onClick = { mapExpanded = !mapExpanded },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (mapExpanded) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                    contentDescription = "Resize map",
                                    tint = Color(0xFF0B4447)
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("street" to "Google Map", "sat" to "Satellite", "terrain" to "Terrain").forEach { (key, lbl) ->
                            FilterChip(
                                selected = mapStyle == key,
                                onClick = {
                                    mapStyle = key
                                    webViewRef?.evaluateJavascript("window.cbSetStyle('$key');", null)
                                },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            // Embedded Interactive Google Maps Tile Engine (zero external CDN, works on all devices)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .height(if (mapExpanded) 500.dp else 320.dp)
                    .background(Color(0xFFE5E7EB))
            ) {
                key(reloadKey) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                settings.loadsImagesAutomatically = true
                                settings.blockNetworkImage = false
                                settings.allowFileAccess = false
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.userAgentString = MOBILE_CHROME_UA
                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        mapReady = true
                                        view?.evaluateJavascript("window.cbSetStyle('$mapStyle');", null)
                                        pushToMap(true)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) mapLoadError = true
                                    }
                                }
                                loadDataWithBaseURL(
                                    "https://www.google.com/",
                                    GOOGLE_MAP_HTML,
                                    "text/html",
                                    "UTF-8",
                                    null
                                )
                                webViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (mapLoadError) {
                    Surface(
                        color = Color.White.copy(alpha = 0.94f),
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 4.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Map tiles failed to load.", fontWeight = FontWeight.Bold)
                            Button(onClick = {
                                mapReady = false
                                mapLoadError = false
                                reloadKey++
                            }) { Text("Reload Map") }
                        }
                    }
                }
            }

            // Active Ride Tracking Card (Live distance in meters + delta + ETA)
            if (rideTarget != null && myLat != null && myLon != null && rideTarget.lat != null && rideTarget.lon != null) {
                val km = haversineKm(myLat!!, myLon!!, rideTarget.lat, rideTarget.lon)
                val meters = (km * 1000.0).roundToInt()
                val moved = rideStartMeters?.let { it - meters } ?: 0
                Surface(
                    color = Color(0xFF062124),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("LIVE RIDE • ${rideTarget.name}", color = Color(0xFF5EEAD4), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    formatDist(km),
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Button(
                                onClick = {
                                    rideTargetUid = null
                                    rideStartMeters = null
                                    webViewRef?.evaluateJavascript("window.cbClearRide();", null)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CodeBihinColors.DangerRed),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("Stop Ride", style = MaterialTheme.typography.labelSmall) }
                        }
                        val progressTxt = when {
                            moved > 0 -> "↓ $moved m closer since start"
                            moved < 0 -> "↑ ${-moved} m farther since start"
                            else -> "Tracking live every 3.5s…"
                        }
                        Text(
                            "$progressTxt  •  Walk ${formatEta(km, 5.0)} • Bike ${formatEta(km, 25.0)} • Car ${formatEta(km, 40.0)}",
                            color = Color(0xFFCBD5E1),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            // Tracked / Shared Users list below map
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (trackedUsers.isEmpty()) {
                Box(Modifier.fillMaxSize()) {
                    EmptyPlaceholder(
                        icon = Icons.Filled.LocationOn,
                        title = if (isOwner) "No active user GPS pings yet" else "No shared locations yet",
                        subtitle = if (isOwner) "Users appear here automatically as red pins once they share GPS." else "Only users actively sharing their live location with you appear on the map."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(trackedUsers, key = { it.uid }) { u ->
                        val km = if (u.lat != null && u.lon != null && myLat != null && myLon != null) {
                            haversineKm(myLat!!, myLon!!, u.lat, u.lon)
                        } else null
                        val isRidingThis = rideTargetUid == u.uid
                        Surface(
                            color = if (isRidingThis) Color(0xFFECFDF5) else Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = u.lat != null && u.lon != null) {
                                    webViewRef?.evaluateJavascript("window.cbFocusUser(${JSONObject.quote(u.uid)}, ${u.lat}, ${u.lon});", null)
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Box(Modifier.size(12.dp).clip(CircleShape).background(if (isRidingThis) Color(0xFF059669) else Color(0xFFDC2626)))
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            OwnerNameWithBadge(
                                                name = u.name,
                                                showBadge = OwnerIdentity.isOwner(uid = u.uid) || VerifiedUsersCache.isVerified(u.uid),
                                                isOwnerBadge = OwnerIdentity.isOwner(uid = u.uid),
                                                verifiedReason = VerifiedUsersCache.reason(u.uid),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                if (u.lat != null && u.lon != null)
                                                    "${u.source} • ${String.format(Locale.US, "%.4f", u.lat)}, ${String.format(Locale.US, "%.4f", u.lon)} • ${formatTimestamp(u.updatedAtMs)}"
                                                else "Waiting for live GPS ping…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = CodeBihinColors.TextSecondary
                                            )
                                        }
                                    }
                                    if (km != null) {
                                        Surface(color = Color(0xFF0B4447), shape = RoundedCornerShape(999.dp)) {
                                            Text(
                                                formatDist(km),
                                                color = Color(0xFF5EEAD4),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                if (u.lat != null && u.lon != null) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                if (isRidingThis) {
                                                    rideTargetUid = null
                                                    rideStartMeters = null
                                                    webViewRef?.evaluateJavascript("window.cbClearRide();", null)
                                                } else {
                                                    rideTargetUid = u.uid
                                                    rideStartMeters = km?.let { (it * 1000.0).roundToInt() }
                                                    pushToMap(false)
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (isRidingThis) CodeBihinColors.DangerRed else Color(0xFF0B4447)
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(
                                                if (isRidingThis) Icons.Filled.Stop else Icons.Filled.Directions,
                                                null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (isRidingThis) "Stop Ride" else "Start Ride", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val url = "https://maps.google.com/maps?daddr=${u.lat},${u.lon}"
                                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Text("Open Maps ↗", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * In-app Owner Control Panel (ONLY shown to verified Owner account).
 * Supports Maintenance Mode, Live Flags, User Block/Suspend/Reactivate,
 * Live Location Sharing setup, Quick Map Tracking, and Global Notification cleanup.
 */
@Composable
fun OwnerControlScreen(
    ownerUid: String,
    settings: SystemSettings,
    onOpenLiveMap: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0=Controls, 1=Users, 2=LocShares, 3=Notifs
    var maintOn by remember(settings.maintenanceMode) { mutableStateOf(settings.maintenanceMode) }
    var maintMsg by remember(settings.maintenanceMessage) { mutableStateOf(settings.maintenanceMessage) }
    var locTrack by remember(settings.internalLocationTracking) { mutableStateOf(settings.internalLocationTracking) }
    var walkieOn by remember(settings.walkieEnabled) { mutableStateOf(settings.walkieEnabled) }
    var screenProt by remember(settings.screenshotProtection) { mutableStateOf(settings.screenshotProtection) }

    var users by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var shares by remember { mutableStateOf<List<OwnerUpdatesApi.LocationShareRule>>(emptyList()) }
    var notifs by remember { mutableStateOf<List<OwnerNotification>>(emptyList()) }
    var shareSubjectIdx by remember { mutableStateOf(0) }
    var shareToAll by remember { mutableStateOf(true) }
    var shareViewerIdx by remember { mutableStateOf(0) }

    fun reloadAll() {
        scope.launch {
            runCatching {
                val uSnap = db.collection("users").get().await()
                users = uSnap.documents.map { d -> d.data.orEmpty() + ("uid" to d.id) }
            }
            runCatching { shares = OwnerUpdatesApi.fetchLocationShares() }
            runCatching { notifs = OwnerUpdatesApi.fetchOwnerNotifications(30) }
        }
    }

    LaunchedEffect(Unit) { reloadAll() }

    Scaffold(
        containerColor = Color.White,
        topBar = { SimpleBackTopBar("Owner Control", "Platform Administration", onBack = onBack) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Color(0xFF062124), contentColor = Color.White) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Controls") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Users") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Share Loc") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Notifs") })
            }

            when (tab) {
                0 -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OwnerToggleRow("Maintenance Mode", "Locks non-owner users out after login", maintOn) { maintOn = it }
                    OutlinedTextField(
                        value = maintMsg,
                        onValueChange = { maintMsg = it.take(300) },
                        label = { Text("Maintenance Message") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OwnerToggleRow("Internal Location Tracking", "Collect device GPS to Control Room", locTrack) { locTrack = it }
                    OwnerToggleRow("Walkie-Talkie Enabled", "Allow Push-to-Talk radio globally", walkieOn) { walkieOn = it }
                    OwnerToggleRow("Screenshot Protection", "Block screenshots (FLAG_SECURE)", screenProt) { screenProt = it }
                    Button(
                        onClick = {
                            scope.launch {
                                runCatching {
                                    db.collection("systemSettings").document("global").update(
                                        mapOf(
                                            "maintenanceMode" to maintOn,
                                            "maintenanceMessage" to maintMsg.trim(),
                                            "internalLocationTracking" to locTrack,
                                            "walkieEnabled" to walkieOn,
                                            "screenshotProtection" to screenProt
                                        )
                                    ).await()
                                    OwnerUpdatesApi.pushPlatformFlags(
                                        internalLocationTracking = locTrack,
                                        screenshotProtection = screenProt,
                                        walkieEnabled = walkieOn,
                                        maintenanceMode = maintOn,
                                        maintenanceMessage = maintMsg.trim()
                                    )
                                }.onSuccess {
                                    Toast.makeText(context, "Settings updated live!", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, "Error: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B4447))
                    ) { Text("Save & Sync Live Settings") }
                    OutlinedButton(
                        onClick = onOpenLiveMap,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Map, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Live Map (Track All Users)")
                    }
                }

                1 -> Column(Modifier.fillMaxSize().padding(12.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Search name / email / uid") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    val filtered = users.filter {
                        val hay = "${it["displayName"]} ${it["email"]} ${it["uid"]}".lowercase()
                        search.isBlank() || hay.contains(search.trim().lowercase())
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it["uid"].toString() }) { u ->
                            val uid = u["uid"].toString()
                            val name = (u["displayName"] as? String).orEmpty().ifBlank { (u["email"] as? String).orEmpty() }
                            val st = (u["accountStatus"] as? String).orEmpty().ifBlank { "APPROVED" }
                            Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OwnerNameWithBadge(
                                        name = "$name • $st",
                                        showBadge = OwnerIdentity.isOwner(uid = uid, email = u["email"] as? String),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text((u["email"] as? String).orEmpty(), style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    db.collection("users").document(uid).update(
                                                        mapOf("accountStatus" to "APPROVED", "disabled" to false, "forceLogout" to false)
                                                    ).await()
                                                    reloadAll()
                                                }
                                            }
                                        }) { Text("Approve", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    db.collection("users").document(uid).update(
                                                        mapOf("accountStatus" to "SUSPENDED", "forceLogout" to true)
                                                    ).await()
                                                    reloadAll()
                                                }
                                            }
                                        }) { Text("Suspend", style = MaterialTheme.typography.labelSmall) }
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                runCatching {
                                                    db.collection("users").document(uid).update(
                                                        mapOf("accountStatus" to "BLOCKED", "disabled" to true, "forceLogout" to true)
                                                    ).await()
                                                    reloadAll()
                                                }
                                            }
                                        }) { Text("Block", color = CodeBihinColors.DangerRed, style = MaterialTheme.typography.labelSmall) }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Button(
                            onClick = onOpenLiveMap,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B4447))
                        ) {
                            Icon(Icons.Filled.Map, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Track All Users on Live Map")
                        }
                    }
                    item {
                        if (users.isNotEmpty()) {
                            val sub = users.getOrElse(shareSubjectIdx) { users.first() }
                            val vwr = users.getOrElse(shareViewerIdx) { users.first() }
                            Surface(color = Color(0xFFF0FDFA), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Share User's Live Location", fontWeight = FontWeight.Bold)
                                    Text("Subject: ${(sub["displayName"] ?: sub["email"])} (tap to cycle)", modifier = Modifier.clickable {
                                        shareSubjectIdx = (shareSubjectIdx + 1) % users.size
                                    }, color = Color(0xFF0B4447))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(selected = shareToAll, onClick = { shareToAll = true }, label = { Text("To ALL Users") })
                                        FilterChip(selected = !shareToAll, onClick = { shareToAll = false }, label = { Text("To Specific User") })
                                    }
                                    if (!shareToAll) {
                                        Text("Viewer: ${(vwr["displayName"] ?: vwr["email"])} (tap to cycle)", modifier = Modifier.clickable {
                                            shareViewerIdx = (shareViewerIdx + 1) % users.size
                                        }, color = Color(0xFF0B4447))
                                    }
                                    Button(onClick = {
                                        scope.launch {
                                            val ok = OwnerUpdatesApi.upsertLocationShare(
                                                subjectUid = sub["uid"].toString(),
                                                subjectName = (sub["displayName"] ?: sub["email"]).toString(),
                                                viewerScope = if (shareToAll) "ALL" else "USER",
                                                viewerUid = if (shareToAll) "" else vwr["uid"].toString(),
                                                viewerName = if (shareToAll) "All Users" else (vwr["displayName"] ?: vwr["email"]).toString(),
                                                sharedByUid = ownerUid
                                            )
                                            if (ok) {
                                                Toast.makeText(context, "Live location share enabled!", Toast.LENGTH_SHORT).show()
                                                reloadAll()
                                            }
                                        }
                                    }) { Text("Enable Share") }
                                }
                            }
                        }
                    }
                    items(shares, key = { it.id }) { s ->
                        Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${s.subjectName} → ${s.viewerName.ifBlank { s.viewerScope }}", fontWeight = FontWeight.Bold)
                                    Text("Active live share", style = MaterialTheme.typography.labelSmall, color = Color(0xFF0F766E))
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        if (OwnerUpdatesApi.deleteLocationShare(s.id)) reloadAll()
                                    }
                                }) { Icon(Icons.Filled.Delete, "Revoke", tint = CodeBihinColors.DangerRed) }
                            }
                        }
                    }
                }

                3 -> LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(notifs, key = { it.id }) { n ->
                        Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(n.title, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Text(n.body, style = MaterialTheme.typography.bodySmall, maxLines = 2, color = CodeBihinColors.TextSecondary)
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        runCatching { db.collection("notifications").document(n.id).delete().await() }
                                        OwnerUpdatesApi.deleteOwnerNotificationGlobally(n.id)
                                        reloadAll()
                                    }
                                }) { Icon(Icons.Filled.Delete, "Delete globally", tint = CodeBihinColors.DangerRed) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CodeBihinColors.TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
