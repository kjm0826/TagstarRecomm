package com.kjm.tagstarrecomm

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.graphics.Color
import android.widget.Toast
import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.text.Editable
import android.text.TextWatcher
import org.json.JSONArray
import org.json.JSONObject

open class MainActivity : Activity() {
    protected open val popup = false
    private var pickedBossId: String? = null
    private var popupFilter: (() -> Unit)? = null

    private val subImageCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val subImageExecutor = java.util.concurrent.Executors.newFixedThreadPool(3)
    private val subImageRequests = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var spinner: Spinner
    private lateinit var status: TextView
    private lateinit var webView: WebView
    private lateinit var adapter: ArrayAdapter<String>
    private val bossNames = mutableListOf<String>()
    private val bossIds = mutableListOf<String>()
    private var sourceReady = false
    private var selectingFromSource = false
    private var retryCount = 0
    private var openSearchWhenReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openSearchWhenReady = intent.getBooleanExtra("open_boss_search", false)
        pickedBossId = getSharedPreferences("tagstar", MODE_PRIVATE).getString("bossId", null)
        loadCachedSubList()
        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.settings.blockNetworkImage = false
        webView.settings.cacheMode = android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
        if (popup) {
            webView.addJavascriptInterface(SourceBridge(), "TagstarAndroid")
        } else {
            webView.addJavascriptInterface(QrBridge(), "TagstarAndroid")
        }
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                if (popup) {
                    retryCount = 0
                    handler.postDelayed({ installSourceBridge() }, 100)
                } else {
                    handler.postDelayed({ installQrWatcher() }, 500)
                }
            }
        }

        if (popup) {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 12, 16, 0)
            }
            root.addView(TextView(this).apply {
                text = "태그스타 추천 위젯"
                textSize = 21f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            root.addView(TextView(this).apply {
                text = "원본 스타더스트 랩의 보스·보유 태그·추천 계산을 연결합니다."
                textSize = 12f
                setPadding(0, 4, 0, 8)
            })

            spinner = Spinner(this)
            adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, bossNames).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            spinner.adapter = adapter
            root.addView(spinner)
            root.addView(Button(this).apply {
                text = "선택한 보스 추천을 위젯에 적용"
                setOnClickListener {
                    val index = spinner.selectedItemPosition
                    if (index in bossIds.indices && sourceReady) syncBoss(bossIds[index])
                    else status.text = "원본 데이터 연결을 기다리는 중입니다."
                }
            })
            status = TextView(this).apply {
                text = "원본 데이터 연결 중…"
                textSize = 12f
                setPadding(0, 2, 0, 8)
            }
            root.addView(status)
            root.addView(webView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            setContentView(android.widget.FrameLayout(this).apply {
                fitsSystemWindows = true
                addView(root)
                root.alpha = 0f
                addView(bossPopup())
            })
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: android.view.View?,
                    position: Int,
                    id: Long
                ) {
                    if (!selectingFromSource && sourceReady && position in bossIds.indices) {
                        syncBoss(bossIds[position])
                    }
                }
            }
        } else {
            // The normal app is a full-screen browser; widget controls stay in the widget popup.
            webView.setBackgroundColor(Color.WHITE)
            setContentView(webView, android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }

        webView.loadUrl("https://shootdoy.github.io/stardust-lab/")
    }

    // The full app keeps the QR auto-save feature without enabling widget controls.
    private fun installQrWatcher() {
        val script = """
            (function() {
              try {
                if (window.__tagstarQrWatch) return;
                var timer = null;
                var exportQr = function(name, node) {
                  var draw = function(source) {
                    var canvas = document.createElement('canvas');
                    canvas.width = canvas.height = 1000;
                    var ctx = canvas.getContext('2d');
                    ctx.fillStyle = '#fff';
                    ctx.fillRect(0, 0, 1000, 1000);
                    ctx.imageSmoothingEnabled = false;
                    ctx.drawImage(source, 80, 80, 840, 840);
                    TagstarAndroid.onQr(name, canvas.toDataURL('image/png'));
                  };
                  try {
                    if (node.tagName.toLowerCase() !== 'svg') { draw(node); return; }
                    var copy = node.cloneNode(true);
                    copy.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
                    copy.setAttribute('width', '840');
                    copy.setAttribute('height', '840');
                    var image = new Image();
                    image.onload = function() { draw(image); };
                    image.src = 'data:image/svg+xml;charset=utf-8,' +
                      encodeURIComponent(new XMLSerializer().serializeToString(copy));
                  } catch(e) { TagstarAndroid.onQr(name, ''); }
                };
                var findQr = function() {
                  var supportRows = typeof SUPPORT !== 'undefined' ? SUPPORT : [];
                  var nodes = document.querySelectorAll('img,canvas,svg');
                  for (var i = 0; i < nodes.length; i++) {
                    var rect = nodes[i].getBoundingClientRect();
                    if (rect.width < 100 || Math.abs(rect.width - rect.height) > rect.width * 0.15) continue;
                    if (rect.top < 0 || rect.bottom > window.innerHeight) continue;
                    var box = nodes[i].parentElement;
                    for (var d = 0; box && box !== document.body && d < 6; d++, box = box.parentElement) {
                      var text = box.innerText || '';
                      var found = text.indexOf('서포트') < 0 ? null :
                        supportRows.filter(function(s){return text.indexOf(s.n) >= 0 && text.indexOf(s.mv) >= 0;})
                          .sort(function(a,b){return b.n.length - a.n.length;})[0];
                      if (found) { exportQr(found.n, nodes[i]); return; }
                      if (text.indexOf('트레이너') >= 0 || /(^|[^A-Za-z])ID([^A-Za-z]|$)/.test(text)) {
                        exportQr('트레이너 ID', nodes[i]);
                        return;
                      }
                    }
                  }
                };
                window.__tagstarQrWatch = new MutationObserver(function() {
                  clearTimeout(timer);
                  timer = setTimeout(findQr, 600);
                });
                window.__tagstarQrWatch.observe(document.body, {subtree:true, childList:true, attributes:true});
                findQr();
              } catch(e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    private fun installSourceBridge() {
        val script = """
            (function() {
              try {
                if (typeof BOSSES === 'undefined' || typeof buildSeq !== 'function' ||
                    typeof setBoss !== 'function' || typeof renderAll !== 'function') return null;
                window.__tagstarBossList = BOSSES.map(function(b) {
                  return {id:b.id, name:b.n, rank:b.r, set:b.s};
                });
                // Use the original Stardust Lab party matcher. Do not re-rank or trim its results.
                var subPool = function() {
                  var all = typeof SUBBY !== 'undefined' ? Array.from(SUBBY.values()) : [];
                  return all.concat(BOSSES).filter(function(f){return f && f.n && f.t;});
                };
                window.__tagstarFoe = function(selected) {
                  if (typeof selected === 'string') {
                    return subPool().filter(function(f){return f.n === selected;})
                      .sort(function(a,b){return (b.r || 0) - (a.r || 0);})[0];
                  }
                  if (!selected || !selected.name) return null;
                  var pool = subPool();
                  if (selected.id != null && selected.id !== "") {
                    var byId = pool.find(function(f){return String(f.id) === String(selected.id);});
                    if (byId) return byId;
                  }
                  var exact = pool.filter(function(f) {
                    return f.n === selected.name &&
                      (selected.rank == null || Number(f.r) === Number(selected.rank)) &&
                      (selected.set == null || String(f.s) === String(selected.set));
                  });
                  return exact[0] || pool.filter(function(f){return f.n === selected.name;})
                    .sort(function(a,b){return (b.r || 0) - (a.r || 0);})[0];
                };

                // Capture the source's own assignPlans() result after renderFoes() runs.
                if (!window.__tagstarAssignCapture && typeof assignPlans === 'function') {
                  window.__tagstarAssignCapture = true;
                  window.__tagstarAssignments = [];
                  var originalAssignPlans = assignPlans;
                  window.assignPlans = function() {
                    var result = originalAssignPlans.apply(this, arguments);
                    var cols = arguments[0];
                    if (Array.isArray(cols) && cols.length === 3 &&
                        cols[0] === 0 && cols[1] === 'B' && cols[2] === 1) {
                      window.__tagstarAssignments.push(result);
                    }
                    return result;
                  };
                }

                window.__tagstarSync = function(id) {
                  try {
                    if (id && BOSSES.some(function(b){return b.id === id;})) {
                      setBoss(id, false);
                      renderAll();
                      if (typeof save === 'function') save();
                    }
                    var boss = BOSSES.find(function(b){return b.id === bossId;});
                    if (!boss) return null;

                    var selectedSubs = (window.__tagstarSubs || []).map(window.__tagstarFoe);
                    var subIds = [0, 1].map(function(i) {
                      return selectedSubs[i] && selectedSubs[i].id ? selectedSubs[i].id : null;
                    });
                    if (typeof foes !== 'undefined' && typeof mode !== 'undefined' && mode === '지역') {
                      foes = subIds;
                    }
                    if (typeof window.__tagstarAssignments !== 'undefined') {
                      window.__tagstarAssignments = [];
                    }
                    renderAll();

                    var supportFoes = null;
                    if (typeof tbMode === 'function' && tbMode() && typeof tbTrainer === 'function') {
                      var trainer = tbTrainer();
                      supportFoes = trainer.start.map(function(id){return SUBBY.get(id);});
                      supportFoes.push(SUBBY.get(trainer.rep));
                    }
                    var effLabel = function(t, foe) {
                      if (typeof t !== 'string' || !t || typeof eff !== 'function') return '';
                      return t + '×' + (Math.round(eff(t, (foe || boss).t) * 100) / 100);
                    };
                    var supportList = SUPPORT.map(function(s) {
                      var score = supportFoes
                        ? supportFoes.filter(function(f){return f && eff(s.t, f.t) > 1;}).length
                        : eff(s.t, boss.t);
                      return {name:s.n, type:s.t, move:s.mv, score:score, eff:effLabel(s.t)};
                    }).sort(function(a,b){return b.score-a.score;});
                    var supportTop = supportList.length ? supportList[0].score : 0;
                    var supportBest = supportList.filter(function(s){return s.score===supportTop;});

                    var rows = [];
                    var partyRows = null;
                    if (typeof window.__tagstarAssignments !== 'undefined' &&
                        window.__tagstarAssignments.length) {
                      var assignments = window.__tagstarAssignments;
                      partyRows = assignments.slice().reverse().find(function(a){return a && !a.failed;}) || assignments[0];
                    }
                    if (partyRows && selectedSubs.some(Boolean) && typeof mode !== 'undefined' && mode === '지역') {
                      var partyFoes = [SUBBY.get(subIds[0]), boss, SUBBY.get(subIds[1])];
                      rows = partyRows.map(function(r, i) {
                        return {result:r, foe:partyFoes[i] || boss};
                      });
                    } else {
                      var rotPick = typeof pickUsable === 'function' ? pickUsable(boss) : null;
                      var seq = buildSeq(boss, rotPick ? rotPick.id : null, false, true);
                      var scoreSeq = tagClass === 'B'
                        ? buildSeq(boss, rotPick ? rotPick.id : null, false, false, true, seq) : null;
                      if (scoreSeq && hsRec[mode] === 1) seq = scoreSeq;
                      rows = seq.map(function(r) { return {result:r, foe:boss}; });
                    }

                    var turns = rows.map(function(item, i) {
                      var r = item && item.result ? item.result : {};
                      var c = r.c || {};
                      var move = r.m || r.move || {};
                      var foe = item.foe || boss;
                      var artKey = c.s + '-' + c.r + '-' + c.n;
                      var imageUrl = TAGART.indexOf(artKey) >= 0
                        ? 'https://shootdoy.github.io/stardust-lab/art/' + encodeURIComponent(artKey) + '.webp?v=db94b25ae7a6' : '';
                      var gimmick = move.tagx || (r && r.mega ? '메가진화' : '');
                      var zMove = /Z기술|Z-MOVE|ZMOVE|\\bZ\\b/i.test(
                        [gimmick, move.n || '', r.tagx || '', r.gimmick || ''].join(' ')
                      );
                      return {
                        turn:i+1, name:c.n || '랜덤 태그', rank:c.r || '', imageUrl:imageUrl,
                        move:move.n || '', gimmick:gimmick,
                        buttonOrder:zMove ? '좌 우 우 좌' : '',
                        damage:Math.round((r && r.dmg) || 0), random:!!(r && r.rand),
                        reused:false, backup:false, eff:effLabel(move.t || move.type, foe),
                        foe:foe.n || ''
                      };
                    });
                    return JSON.stringify({
                      bossId:bossId, boss:boss.n, rank:boss.r,
                      types:(boss.t || []).join(' / '), turns:turns,
                      weak:['노말','불꽃','물','풀','전기','얼음','격투','독','땅','비행','에스퍼','벌레','바위','고스트','드래곤','악','강철','페어리']
                        .map(function(t){return {t:t, m:typeof eff === 'function' ? eff(t, boss.t) : 1};})
                        .filter(function(x){return x.m > 1;})
                        .sort(function(a,b){return b.m - a.m;})
                        .map(function(x){return x.t + '×' + (Math.round(x.m * 10) / 10);}).join(' '),
                      bossImageUrl: TAGART.indexOf(boss.s + '-' + boss.r + '-' + boss.n) >= 0
                        ? 'https://shootdoy.github.io/stardust-lab/art/' + encodeURIComponent(boss.s + '-' + boss.r + '-' + boss.n) + '.webp?v=db94b25ae7a6' : '',
                      support:supportBest.map(function(s){return {eff:s.eff,name:s.name,type:s.type,move:s.move,score:s.score,imageBase64:SUPIMG[s.name] || ''};}),
                      supportRank:supportList,
                      tickets:supportList.map(function(s){return {name:s.name,move:s.move,imageBase64:SUPIMG[s.name] || ''};}),
                      supportMode:supportFoes ? '상대 3+1 기준' : '보스 약점 기준',
                      ownedCount:owned ? owned.size : 0,
                      ko2:!!(rows[0] && rows[0].result && rows[0].result.ko2),
                      risky:!!(rows[0] && rows[0].result && rows[0].result.risky),
                      failed:!!(rows[0] && rows[0].result && rows[0].result.failed)
                    });
                  } catch(e) { return JSON.stringify({error:String(e)}); }
                };
                if (!window.__tagstarPopup && !window.__tagstarQrWatch) {
                  var timer = null;
                  var exportQr = function(name, node) {
                    var draw = function(source) {
                      var canvas = document.createElement('canvas');
                      canvas.width = canvas.height = 1000;
                      var ctx = canvas.getContext('2d');
                      ctx.fillStyle = '#fff';
                      ctx.fillRect(0, 0, 1000, 1000);
                      ctx.imageSmoothingEnabled = false;
                      ctx.drawImage(source, 80, 80, 840, 840);
                      TagstarAndroid.onQr(name, canvas.toDataURL('image/png'));
                    };
                    try {
                      if (node.tagName.toLowerCase() !== 'svg') { draw(node); return; }
                      var copy = node.cloneNode(true);
                      copy.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
                      copy.setAttribute('width', '840');
                      copy.setAttribute('height', '840');
                      var image = new Image();
                      image.onload = function() { draw(image); };
                      image.src = 'data:image/svg+xml;charset=utf-8,' +
                        encodeURIComponent(new XMLSerializer().serializeToString(copy));
                    } catch(e) { TagstarAndroid.onQr(name, ''); }
                  };
                  var findQr = function() {
                    var nodes = document.querySelectorAll('img,canvas,svg');
                    for (var i = 0; i < nodes.length; i++) {
                      var rect = nodes[i].getBoundingClientRect();
                      if (rect.width < 100 || Math.abs(rect.width - rect.height) > rect.width * 0.15) continue;
                      if (rect.top < 0 || rect.bottom > window.innerHeight) continue;
                      var box = nodes[i].parentElement;
                      for (var d = 0; box && box !== document.body && d < 6; d++, box = box.parentElement) {
                        var text = box.innerText || '';
                        var found = text.indexOf('서포트') < 0 ? null :
                          SUPPORT.filter(function(s){return text.indexOf(s.n) >= 0 && text.indexOf(s.mv) >= 0;})
                            .sort(function(a,b){return b.n.length - a.n.length;})[0];
                        if (found) { exportQr(found.n, nodes[i]); return; }
                        if (text.indexOf('트레이너') >= 0 || /(^|[^A-Za-z])ID([^A-Za-z]|$)/.test(text)) {
                          exportQr('트레이너 ID', nodes[i]);
                          return;
                        }
                      }
                    }
                  };
                  window.__tagstarQrWatch = new MutationObserver(function() {
                    clearTimeout(timer);
                    timer = setTimeout(findQr, 600);
                  });
                  window.__tagstarQrWatch.observe(document.body, {subtree:true, childList:true, attributes:true});
                }
                TagstarAndroid.onBossList(JSON.stringify(window.__tagstarBossList));
                var subRows = subPool().filter(function(f){return f.n && f.s && f.r != null;})
                  .map(function(f){var key=f.s+'-'+f.r+'-'+f.n;return {
                    id:String(f.id || ''), name:f.n, rank:Number(f.r)||0, set:String(f.s || '1'),
                    imageUrl:TAGART.indexOf(key)>=0 ? 'https://shootdoy.github.io/stardust-lab/art/'+encodeURIComponent(key)+'.webp?v=db94b25ae7a6' : ''
                  };});
                var uniqueSubRows = [], seenSubRows = {};
                subRows.sort(function(a,b){return a.name.localeCompare(b.name,'ko') || b.rank-a.rank || a.set.localeCompare(b.set);})
                  .forEach(function(f){var k=f.id || (f.name+'|'+f.rank+'|'+f.set);if(!seenSubRows[k]){seenSubRows[k]=true;uniqueSubRows.push(f);}});
                TagstarAndroid.onSubList(JSON.stringify(uniqueSubRows));
                return window.__tagstarSync(null);
              } catch(e) { return null; }
            })();
        """.trimIndent()
        webView.evaluateJavascript("window.__tagstarPopup=" + popup + ";" + subsScript() + script) { result ->
            if (result == null || result == "null") {
                retryCount++
                if (retryCount < 20) handler.postDelayed({ installSourceBridge() }, 1000)
                else status.text = "원본 계산 엔진을 불러오지 못했습니다. 인터넷 연결을 확인하세요."
                return@evaluateJavascript
            }
            sourceReady = true
            handler.removeCallbacks(watchSource)
            if (!popup) handler.postDelayed(watchSource, 2000)
            val savedId = getSharedPreferences("tagstar", MODE_PRIVATE).getString("bossId", null)
            if (!savedId.isNullOrBlank()) syncBoss(savedId) else consumeRecommendation(result)
        }
    }

    private var sourceState = ""
    private val watchSource: Runnable = object : Runnable {
        override fun run() {
            webView.evaluateJavascript(
                "(function(){try{return bossId+':'+(owned?owned.size:0)}catch(e){return ''}})()"
            ) { state ->
                if (state != null && state != sourceState) {
                    sourceState = state
                    syncCurrent()
                }
            }
            handler.postDelayed(this, 2000)
        }
    }

    private fun syncCurrent() {
        webView.evaluateJavascript(subsScript() + "window.__tagstarSync ? window.__tagstarSync(null) : null") { result ->
            if (result != null && result != "null") consumeRecommendation(result)
        }
    }

    private data class SubPokemon(val id: String, val name: String, val rank: Int, val set: String, val imageUrl: String)
    private val subPokemon = mutableListOf<SubPokemon>()

    private fun loadCachedSubList() {
        if (subPokemon.isNotEmpty()) return
        val cached = getSharedPreferences("tagstar", MODE_PRIVATE).getString("subPokemonCache", null) ?: return
        try {
            val rows = JSONArray(cached)
            for (i in 0 until rows.length()) {
                val item = rows.optJSONObject(i) ?: continue
                subPokemon.add(SubPokemon(item.optString("id"), item.optString("name"), item.optInt("rank"), item.optString("set", "1"), item.optString("imageUrl")))
            }
        } catch (_: Exception) { subPokemon.clear() }
    }

    private fun savedSub(slot: Int): JSONObject? {
        val raw = getSharedPreferences("tagstar", MODE_PRIVATE).getString("sub$slot", "").orEmpty()
        if (raw.isBlank()) return null
        return try {
            if (raw.startsWith("{")) JSONObject(raw) else JSONObject().put("name", raw)
        } catch (_: Exception) { JSONObject().put("name", raw) }
    }

    // Keep sub1/sub2 positions intact: the original engine maps them to left/right opponents.
    private fun subsScript(): String {
        val chosen = JSONArray()
        for (slot in 1..2) chosen.put(savedSub(slot) ?: JSONObject.NULL)
        return "window.__tagstarSubs=$chosen;"
    }

    private fun pickSub(slot: Int, button: Button) {
        // Native ListView: no WebView creation, HTML parsing, JS bridge or page rendering.
        // ListView recycles rows, while filtering only scans the small in-memory list.
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("서브 $slot 선택")
            .setNegativeButton("닫기", null)
            .create()

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val input = EditText(this).apply {
            hint = "포켓몬 이름 검색"
            textSize = 16f
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            inputType = android.text.InputType.TYPE_CLASS_TEXT
        }
        val clearButton = Button(this).apply {
            text = "서브 선택 해제"
            setOnClickListener {
                getSharedPreferences("tagstar", MODE_PRIVATE).edit().remove("sub$slot").apply()
                button.text = subLabel(slot)
                updateWidgets()
                dialog.dismiss()
                syncCurrent()
            }
        }
        val info = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
        val empty = TextView(this).apply {
            text = "검색 결과가 없습니다."
            textSize = 14f
            gravity = android.view.Gravity.CENTER
            visibility = android.view.View.GONE
        }

        val rows = subPokemon.toList()
        val filtered = rows.toMutableList()
        val selectedId = savedSub(slot)?.optString("id").orEmpty()

        class RowHolder(
            val image: android.widget.ImageView,
            val title: TextView,
            val detail: TextView
        )

        val listAdapter = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): SubPokemon = filtered[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val holder: RowHolder
                val row: android.view.View
                if (convertView == null) {
                    val image = android.widget.ImageView(this@MainActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        setBackgroundColor(Color.parseColor("#F1F2F6"))
                    }
                    val title = TextView(this@MainActivity).apply {
                        textSize = 16f
                        setTextColor(Color.BLACK)
                        setTypeface(null, android.graphics.Typeface.BOLD)
                    }
                    val detail = TextView(this@MainActivity).apply {
                        textSize = 12f
                        setTextColor(Color.DKGRAY)
                    }
                    val labels = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(12), 0, dp(8), 0)
                        addView(title)
                        addView(detail)
                    }
                    row = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(8), dp(5), dp(8), dp(5))
                        addView(image)
                        addView(labels, LinearLayout.LayoutParams(0, dp(66), 1f))
                    }
                    holder = RowHolder(image, title, detail)
                    row.tag = holder
                } else {
                    row = convertView
                    holder = row.tag as RowHolder
                }

                val pokemon = getItem(position)
                val isSelected = pokemon.id.isNotBlank() && pokemon.id == selectedId
                holder.title.text = (if (isSelected) "✓  " else "") + pokemon.name
                holder.title.setTextColor(if (isSelected) Color.rgb(190, 105, 0) else Color.BLACK)
                holder.detail.text = (if (pokemon.rank > 0) "★ ${pokemon.rank}" else "레귤러") + "  ·  ${pokemon.set}탄"
                holder.image.tag = pokemon.id
                holder.image.setImageDrawable(null)

                if (pokemon.imageUrl.isNotBlank()) {
                    val cached = subImageCache.get(pokemon.imageUrl)
                    if (cached != null) {
                        holder.image.setImageBitmap(cached)
                    } else if (subImageRequests.add(pokemon.imageUrl)) {
                        subImageExecutor.execute {
                            var bitmap: Bitmap? = null
                            try {
                                val connection = java.net.URL(pokemon.imageUrl).openConnection()
                                connection.connectTimeout = 2500
                                connection.readTimeout = 3500
                                connection.getInputStream().use { bitmap = BitmapFactory.decodeStream(it) }
                                bitmap?.let { subImageCache.put(pokemon.imageUrl, it) }
                            } catch (_: Exception) {
                            } finally {
                                subImageRequests.remove(pokemon.imageUrl)
                            }
                            val loaded = bitmap
                            if (loaded != null) runOnUiThread {
                                if (holder.image.tag == pokemon.id) holder.image.setImageBitmap(loaded)
                            }
                        }
                    }
                }
                return row
            }
        }

        val list = ListView(this).apply {
            adapter = listAdapter
            dividerHeight = dp(1)
            emptyView = empty
            setOnItemClickListener { _, _, position, _ ->
                val pokemon = filtered.getOrNull(position) ?: return@setOnItemClickListener
                val selected = JSONObject()
                    .put("id", pokemon.id)
                    .put("name", pokemon.name)
                    .put("rank", pokemon.rank)
                    .put("set", pokemon.set)
                getSharedPreferences("tagstar", MODE_PRIVATE).edit()
                    .putString("sub$slot", selected.toString()).apply()
                button.text = subLabel(slot)
                updateWidgets()
                dialog.dismiss()
                syncCurrent()
            }
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                filtered.clear()
                if (query.isEmpty()) filtered.addAll(rows)
                else filtered.addAll(rows.filter { it.name.contains(query, ignoreCase = true) })
                listAdapter.notifyDataSetChanged()
                info.text = "검색 결과 ${filtered.size}종"
                empty.visibility = if (filtered.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50)
            ))
            addView(clearButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(info)
            addView(list, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            addView(empty, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
            ))
        }

        dialog.setView(content)
        dialog.show()
        dialog.window?.apply {
            setLayout(
                (resources.displayMetrics.widthPixels * 0.94).toInt(),
                (resources.displayMetrics.heightPixels * 0.78).toInt()
            )
            setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        }
        // Pikachu is prefilled for the current diagnostic; clearing it searches all Pokémon.
        input.setSelection(input.text.length)
        input.requestFocus()
        input.postDelayed({
            if (dialog.isShowing) {
                (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                    ?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }, 180)
    }

    private fun subLabel(slot: Int): String {
        val selected = savedSub(slot) ?: return "서브$slot: $NO_SUB"
        val rank = selected.optInt("rank", 0)
        val name = selected.optString("name")
        return "서브$slot: " + name + if (rank > 0) " ★$rank" else ""
    }

    private fun syncBoss(id: String) {
        if (!sourceReady) return
        webView.evaluateJavascript(
            subsScript() + "window.__tagstarSync ? window.__tagstarSync(${JSONObject.quote(id)}) : null"
        ) { result ->
            if (result != null && result != "null") consumeRecommendation(result)
        }
    }

    private fun consumeRecommendation(raw: String) {
        try {
            val payload = if (raw.startsWith("\"")) {
                org.json.JSONTokener(raw).nextValue() as String
            } else raw
            val decoded = JSONObject(payload)
            if (decoded.has("error")) {
                status.text = "추천 계산 오류: " + decoded.optString("error")
                return
            }
            val boss = decoded.optString("boss", "보스")
            val bossId = decoded.optString("bossId")
            val types = decoded.optString("types")
            val turns = decoded.optJSONArray("turns") ?: JSONArray()
            val lines = mutableListOf<String>()
            for (i in 0 until turns.length()) {
                val row = turns.optJSONObject(i) ?: continue
                val name = row.optString("name", "미추천")
                val rank = row.optString("rank")
                val move = row.optString("move")
                val gimmick = row.optString("gimmick")
                val damage = row.optInt("damage", 0)
                val rankText = if (rank.isNotBlank()) " ★$rank" else ""
                val moveText = if (move.isNotBlank()) " · $move" else ""
                val gimmickText = if (gimmick.isNotBlank()) " ($gimmick)" else ""
                val buttonOrder = row.optString("buttonOrder")
                val buttonOrderText = if (buttonOrder.isNotBlank()) " · 버튼 순서: $buttonOrder" else ""
                val damageText = if (damage > 0) " · 화력 $damage" else ""
                lines.add("${i + 1}턴  $name$rankText$moveText$gimmickText$buttonOrderText$damageText")
            }
            if (lines.isEmpty()) lines.add("보유 태그를 등록하면 추천이 표시됩니다.")
            decoded.optJSONArray("tickets")?.let {
                java.io.File(filesDir, SupportTicketActivity.FILE_NAME).writeText(it.toString())
            }
            val support = decoded.optJSONArray("support") ?: JSONArray()
            val supportTop = support.optJSONObject(0)
            getSharedPreferences("tagstar", MODE_PRIVATE).edit()
                .putString("boss", boss)
                .putString("bossId", bossId)
                .putString("types", types)
                .putString("weak", decoded.optString("weak"))
                .putString("supportEff", support.optJSONObject(0)?.optString("eff") ?: "")
                .putString("cards", lines.joinToString("\n"))
                .putString("turnsJson", turns.toString())
                .putString("bossImageUrl", decoded.optString("bossImageUrl"))
                .putString("supportName", supportTop?.optString("name") ?: "")
                .putString("supportMove", supportTop?.optString("move") ?: "")
                .putString("supportImageBase64", supportTop?.optString("imageBase64") ?: "")
                .putString("supportMode", decoded.optString("supportMode"))
                .putInt("ownedCount", decoded.optInt("ownedCount"))
                .putBoolean("ko2", decoded.optBoolean("ko2"))
                .putBoolean("risky", decoded.optBoolean("risky"))
                .apply()

            val index = bossIds.indexOf(bossId)
            if (index >= 0 && spinner.selectedItemPosition != index) {
                selectingFromSource = true
                spinner.setSelection(index)
                selectingFromSource = false
            }
            status.text = "$boss · ${decoded.optInt("ownedCount")}장 보유 · 위젯 추천 갱신 완료"
            updateWidgets()
        } catch (e: Exception) {
            status.text = "추천 결과 처리 실패: ${e.message ?: "알 수 없는 오류"}"
        }
    }

    private fun showBossSearch() {
        if (bossNames.isEmpty()) {
            status.text = "보스 목록을 불러오는 중입니다."
            openSearchWhenReady = true
            return
        }

        val searchInput = EditText(this).apply {
            hint = "보스 이름 입력"
            setSingleLine(true)
            setPadding(24, 16, 24, 16)
        }
        val filteredNames = bossNames.toMutableList()
        val searchAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filteredNames)
        val listView = ListView(this).apply {
            adapter = searchAdapter
            dividerHeight = 1
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(searchInput, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(listView, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("보스 검색")
            .setView(content)
            .setNegativeButton("닫기", null)
            .create()

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim().orEmpty()
                filteredNames.clear()
                filteredNames.addAll(bossNames.filter { it.contains(query, ignoreCase = true) })
                searchAdapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        listView.setOnItemClickListener { _, _, position, _ ->
            val selectedName = filteredNames.getOrNull(position) ?: return@setOnItemClickListener
            val index = bossNames.indexOf(selectedName)
            if (index >= 0) {
                spinner.setSelection(index)
                syncBoss(bossIds[index])
            }
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun saveQr(name: String, dataUrl: String) {
        try {
            val bytes = Base64.decode(dataUrl.substringAfter(','), Base64.DEFAULT)
            val qr = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (qr == null || !looksLikeQr(qr)) {
                // Ordinary artwork near the word ID also reaches this point, so stay quiet for it.
                if (name != SupportTicketActivity.TRAINER_ID) {
                    Toast.makeText(this, "$name QR을 읽지 못했습니다.", Toast.LENGTH_LONG).show()
                }
                return
            }
            SupportTicketActivity.qrFile(this, name).writeBytes(bytes)
            Toast.makeText(this, "$name QR 저장 완료", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            val message = "QR 저장 실패: ${e.message ?: "알 수 없는 오류"}"
            if (popup) status.text = message
            else Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    // A blank or single-colour picture must never be stored as a ticket code.
    private fun looksLikeQr(bitmap: Bitmap): Boolean {
        var dark = 0
        var light = 0
        var total = 0
        for (x in 100 until bitmap.width - 100 step 10) {
            for (y in 100 until bitmap.height - 100 step 10) {
                val level = Color.luminance(bitmap.getPixel(x, y))
                if (level < 0.15f) dark++
                if (level > 0.6f) light++
                total++
            }
        }
        // A code is almost entirely dark or light, unlike card artwork.
        return total > 0 && dark * 100 / total in 20..80 && (dark + light) * 100 / total >= 85
    }

    private fun bossPopup(): android.view.View {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val input = EditText(this).apply {
            hint = "보스 이름 검색"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#FFBCA9FF"))
        }
        val message = TextView(this).apply {
            text = "보스 목록을 불러오는 중…"
            setTextColor(Color.parseColor("#FFBCA9FF"))
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        val shown = mutableListOf<String>()
        val listAdapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, shown) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val view = super.getView(position, convertView, parent) as TextView
                val selectedId = pickedBossId ?: getSharedPreferences("tagstar", MODE_PRIVATE).getString("bossId", null)
                val rowId = bossIds.getOrNull(bossNames.indexOf(getItem(position)))
                val selected = !selectedId.isNullOrBlank() && rowId == selectedId
                view.text = (if (selected) "✓  " else "     ") + getItem(position).orEmpty()
                view.setTextColor(if (selected) Color.parseColor("#FFFFD166") else Color.WHITE)
                view.setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                return view
            }
        }
        val list = ListView(this).apply { adapter = listAdapter }
        popupFilter = {
            val query = input.text.toString().trim()
            shown.clear()
            shown.addAll(bossNames.filter { it.contains(query, ignoreCase = true) })
            listAdapter.notifyDataSetChanged()
            message.text = if (bossNames.isEmpty()) "보스 목록을 불러오는 중…" else "보스를 고르면 위젯에 적용됩니다."
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                popupFilter?.invoke()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        list.setOnItemClickListener { _, _, position, _ ->
            val index = bossNames.indexOf(shown.getOrNull(position))
            if (index >= 0) {
                pickedBossId = bossIds[index]
                listAdapter.notifyDataSetChanged()
                message.text = "${shown[position]} 적용 중…"
                syncBoss(bossIds[index])
            }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#FF24185A"))
                cornerRadius = dp(22).toFloat()
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            addView(TextView(this@MainActivity).apply {
                text = "보스 검색"
                textSize = 18f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            addView(LinearLayout(this@MainActivity).apply {
                for (slot in 1..2) {
                    addView(Button(this@MainActivity).apply {
                        text = subLabel(slot)
                        textSize = 12f
                        setOnClickListener { pickSub(slot, this) }
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                }
            })
            addView(Button(this@MainActivity).apply {
                text = "현재 보스에 서브 적용"
                textSize = 12f
                setOnClickListener {
                    val savedId = getSharedPreferences("tagstar", MODE_PRIVATE).getString("bossId", null)
                    if (sourceReady && !savedId.isNullOrBlank()) {
                        pickedBossId = savedId
                        message.text = "적용 중…"
                        syncBoss(savedId)
                    }
                }
            })
            addView(input)
            addView(message)
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(Button(this@MainActivity).apply {
                text = "닫기"
                setOnClickListener { finish() }
            })
        }
        return android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#B3000000"))
            setPadding(dp(24), dp(48), dp(24), dp(48))
            setOnClickListener { finish() }
            addView(
                card,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    // A boss picked in the popup must survive returning to the full app.
    override fun onResume() {
        super.onResume()
        val savedId = getSharedPreferences("tagstar", MODE_PRIVATE).getString("bossId", null)
        if (popup && sourceReady && !savedId.isNullOrBlank()) syncBoss(savedId)
    }

    private fun updateWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, RecommendationWidgetProvider::class.java))
        RecommendationWidgetProvider().onUpdate(this, manager, ids)
    }

    inner class QrBridge {
        @JavascriptInterface
        fun onQr(name: String, dataUrl: String) {
            runOnUiThread { saveQr(name, dataUrl) }
        }
    }

    inner class SourceBridge {
        @JavascriptInterface
        fun onQr(name: String, dataUrl: String) {
            runOnUiThread { saveQr(name, dataUrl) }
        }

        @JavascriptInterface
        fun onSubList(json: String) {
            runOnUiThread {
                val rows = JSONArray(json)
                subPokemon.clear()
                for (i in 0 until rows.length()) {
                    val item = rows.optJSONObject(i) ?: continue
                    subPokemon.add(SubPokemon(
                        item.optString("id"),
                        item.optString("name"),
                        item.optInt("rank", 0),
                        item.optString("set", "1"),
                        item.optString("imageUrl")
                    ))
                }
                getSharedPreferences("tagstar", MODE_PRIVATE).edit()
                    .putString("subPokemonCache", rows.toString()).apply()
            }
        }

        @JavascriptInterface
        fun onBossList(json: String) {
            runOnUiThread {
                try {
                    val array = JSONArray(json)
                    bossNames.clear()
                    bossIds.clear()
                    for (i in 0 until array.length()) {
                        val item = array.getJSONObject(i)
                        bossNames.add(item.optString("name") + " · ★" + item.optString("rank"))
                        bossIds.add(item.optString("id"))
                    }
                    adapter.notifyDataSetChanged()
                    sourceReady = true
                    popupFilter?.invoke()
                    if (openSearchWhenReady && bossNames.isNotEmpty()) {
                        openSearchWhenReady = false
                        handler.postDelayed({ if (!isFinishing) showBossSearch() }, 250)
                    }
                } catch (_: Exception) {
                    status.text = "보스 목록을 읽지 못했습니다."
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("open_boss_search", false)) {
            if (sourceReady && bossNames.isNotEmpty()) {
                handler.post { if (!isFinishing) showBossSearch() }
            } else {
                openSearchWhenReady = true
            }
        }
    }

    // Tags registered on the source page reach the widget when the user leaves the app.
    override fun onPause() {
        if (sourceReady && !popup) syncCurrent()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView.removeJavascriptInterface("TagstarAndroid")
        webView.destroy()
        subImageExecutor.shutdownNow()
        super.onDestroy()
    }
}

private const val NO_SUB = "없음"
