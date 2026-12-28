package bridge

import "net/http"

func (a *App) handleUI(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRequest(r.RemoteAddr) {
		http.Error(w, "Halaman bridge hanya dapat dibuka di PC counter.", http.StatusForbidden)
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_, _ = w.Write([]byte(uiHTML))
}

const uiHTML = `<!doctype html>
<html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>WarnetKu Bridge</title>
<style>
:root{color-scheme:dark;--bg:#0b1016;--card:#141d28;--text:#eef6f2;--muted:#9fb0ad;--lime:#b7f34a;--cyan:#57d7e8;--line:#ffffff22}
*{box-sizing:border-box}body{margin:0;font-family:Segoe UI,system-ui,sans-serif;background:radial-gradient(circle at 15% 0,#17352f,transparent 38%),var(--bg);color:var(--text)}
main{max-width:980px;margin:auto;padding:28px}h1{margin:0;font-size:34px}.sub{color:var(--muted);line-height:1.55}
.grid{display:grid;grid-template-columns:1.2fr .8fr;gap:18px;margin-top:22px}@media(max-width:760px){.grid{grid-template-columns:1fr}}
.card{background:linear-gradient(145deg,#ffffff14,#ffffff08);border:1px solid var(--line);border-radius:22px;padding:22px;backdrop-filter:blur(16px)}
button{border:0;border-radius:14px;padding:13px 18px;font-weight:700;cursor:pointer;background:var(--lime);color:#10160b;margin:4px 4px 4px 0}
button.secondary{background:#ffffff18;color:var(--text);border:1px solid var(--line)}button.danger{background:#ff7766;color:#21100d}
input,textarea{width:100%;margin:6px 0 12px;padding:12px;border-radius:12px;border:1px solid var(--line);background:#0c131c;color:var(--text)}
label{font-size:13px;color:var(--muted)}#qr{width:min(320px,100%);aspect-ratio:1;background:white;border-radius:18px;padding:10px;display:none}
.code{font-size:42px;letter-spacing:8px;font-weight:800;color:var(--lime)}pre{white-space:pre-wrap;background:#081019;border-radius:14px;padding:14px;color:#c8d8d2;max-height:240px;overflow:auto}
.pill{display:inline-block;padding:6px 10px;border:1px solid var(--line);border-radius:999px;color:var(--cyan)}small{color:var(--muted)}
</style></head><body><main>
<p class="pill">Otozuku · WarnetKu · Smart Billing read-only</p>
<h1>WarnetKu Bridge</h1>
<p class="sub">Klik <b>Mulai</b>, lalu scan QR dari Otozuku &gt; WarnetKu &gt; Smart Billing. Bridge hanya membaca Smart Billing; tidak mengubah billing.</p>
<div class="grid">
<section class="card">
<h2 id="state">Belum dimulai</h2><p id="detail" class="sub"></p>
<button onclick="post('/api/admin/start')">Mulai</button>
<button class="secondary" onclick="post('/api/admin/stop')">Berhenti</button>
<button class="secondary" onclick="simulate()">Mode simulasi</button>
<button class="secondary" onclick="post('/api/admin/firewall')">Izin Windows Firewall</button>
<p><small>Mode simulasi hanya untuk tes dan selalu diberi label simulasi di Otozuku.</small></p>
<h3>Log</h3><pre id="logs"></pre>
</section>
<section class="card">
<h2>Scan QR</h2><img id="qr" alt="QR pairing WarnetKu Bridge">
<p class="sub">Kode manual</p><div class="code" id="code">------</div><p id="address" class="sub"></p>
<p class="sub">Alamat PC counter yang terdeteksi. QR berisi semua alamat dan HP mencoba satu per satu. Jika pairing gagal, pilih alamat yang satu jaringan dengan HP, klik <b>Izin Windows Firewall</b>, lalu scan lagi.</p>
<div id="hosts"></div><p id="expiry" class="sub"></p>
</section>
</div>
<section class="card" style="margin-top:18px">
<h2>Jika database belum ditemukan</h2>
<p class="sub">Bridge mencari Smart Billing dan SQL Server lokal otomatis. Isi bagian ini hanya bila operator memakai akun SQL read-only khusus. Password disimpan terenkripsi DPAPI di PC counter dan tidak dikirim ke HP.</p>
<label>Host SQL</label><input id="host" placeholder="127.0.0.1">
<label>Port</label><input id="port" type="number" placeholder="1433">
<label>Instance</label><input id="instance" placeholder="SQLEXPRESS (opsional)">
<label>Database</label><input id="database" placeholder="Nama database Smart Billing (opsional)">
<label>User SQL read-only</label><input id="user" autocomplete="username">
<label>Password</label><input id="password" type="password" autocomplete="current-password">
<h3>Akses internet (relay Supabase, opsional)</h3>
<p class="sub">Isi Project URL dan anon/publishable key Supabase setelah menjalankan <b>docs/supabase/warnetku-relay.sql</b> sekali di SQL Editor. Bridge mengirim snapshot read-only keluar lewat HTTPS; tidak perlu port forwarding. Jangan isi service-role key.</p>
<label>Supabase Project URL</label><input id="relayUrl" placeholder="https://xxxx.supabase.co">
<label>Anon / publishable key</label><input id="relayKey" autocomplete="off">
<button onclick="credentials()">Simpan dan cari lagi</button>
<button class="secondary" onclick="location='/api/admin/diagnostics'">Unduh diagnostik metadata</button>
<button class="secondary" onclick="autostart()">Aktifkan auto-start</button>
<button class="danger" onclick="revoke()">Cabut semua HP</button>
</section>
<p class="sub">Dibuat oleh Fikri · TikTok @gtfelaina · GitHub Clover-cmd · GPL-3.0</p>
</main><script>
async function post(url,body={}){await fetch(url,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});refresh()}
async function simulate(){if(confirm('Aktifkan data simulasi untuk pengujian?'))post('/api/admin/simulate',{enabled:true})}
async function credentials(){post('/api/admin/credentials',{host:host.value,port:Number(port.value||0),instance:instance.value,database:database.value,user:user.value,password:password.value,relayUrl:relayUrl.value,relayKey:relayKey.value});password.value=''}
async function autostart(){post('/api/admin/autostart',{enabled:true})}
async function revoke(){if(confirm('Cabut akses semua HP yang sudah pairing?'))post('/api/admin/revoke',{})}
let selectedHost='',lastQrKey='';
async function refresh(){try{let s=await(await fetch('/api/admin/status')).json();
state.textContent=s.running?(s.simulate?'Mode simulasi aktif':'Bridge aktif'):'Belum dimulai';
detail.textContent=[s.databaseStatus,s.diagnostic,s.smartBillingFound?'Smart Billing terdeteksi':'',s.relayConfigured?(s.relayStatus||'Relay terkonfigurasi'):'Relay internet belum dikonfigurasi'].filter(Boolean).join(' · ');
code.textContent=s.pairingCode||'------';address.textContent=(selectedHost||s.host)+':'+s.port+' · '+s.name;
logs.textContent=(s.logs||[]).join('\n');
hosts.innerHTML=(s.hosts||[]).map(h=>'<button class="secondary" onclick="selectHost(\''+h.ip+'\')">'+h.ip+':'+s.port+' · '+h.interface+' · '+h.reason+'</button>').join('');
expiry.textContent=s.pairingExpiresAt?('QR/kode berlaku sampai '+new Date(s.pairingExpiresAt).toLocaleTimeString()):'';
let qrKey=(s.pairingCode||'')+'|'+selectedHost;
if(s.running&&s.pairingCode){if(qrKey!==lastQrKey){lastQrKey=qrKey;qr.src='/api/admin/qr.png?host='+encodeURIComponent(selectedHost)}qr.style.display='block'}else{qr.style.display='none';lastQrKey=''}
}catch(e){state.textContent='Bridge tidak merespons'}}
function selectHost(ip){selectedHost=ip;lastQrKey='';refresh()}
refresh();setInterval(refresh,3000);
</script></body></html>`
