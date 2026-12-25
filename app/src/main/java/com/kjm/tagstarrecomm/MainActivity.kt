package com.kjm.tagstarrecomm

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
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

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.addJavascriptInterface(SourceBridge(), "TagstarAndroid")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                retryCount = 0
                handler.postDelayed({ installSourceBridge() }, 1200)
            }
        }
        root.addView(webView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(android.widget.FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(root)
            if (popup) {
                root.alpha = 0f
                addView(bossPopup())
            }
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
        webView.loadUrl("https://shootdoy.github.io/stardust-lab/")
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
                // Three different Pokemon. Missing ranks come from asking the source calculator again
                // without the tags already picked; the last resort repeats the hardest hitting one.
                window.__tagstarPicks = function(boss, seq) {
                  var names = {}, picks = [];
                  var real = function(r) { return r && r.c && !r.rand; };
                  var take = function(rows, backup) {
                    rows.filter(real).forEach(function(r) {
                      if (picks.length < 3 && !names[r.c.n]) {
                        names[r.c.n] = true;
                        picks.push(Object.assign({}, r, {backup:backup}));
                      }
                    });
                  };
                  var has = function(rows, c) {
                    return rows.some(function(r) { return real(r) && r.c.n === c.n && r.c.r === c.r; });
                  };
                  take(seq, false);
                  if (picks.length && picks.length < 3 && owned instanceof Set) {
                    var original = Array.from(owned);
                    try {
                      var rows = seq;
                      for (var round = 0; round < 20 && picks.length < 3; round++) {
                        var first = rows.filter(real)[0];
                        if (!first) break;
                        var removed = Array.from(owned).some(function(key) {
                          owned.delete(key);
                          if (!has(buildSeq(boss), first.c)) return true;
                          owned.add(key);
                          return false;
                        });
                        if (!removed) break;
                        rows = buildSeq(boss);
                        take(rows, true);
                      }
                    } finally {
                      owned.clear();
                      original.forEach(function(key) { owned.add(key); });
                    }
                  }
                  if (picks.length) {
                    var best = picks.reduce(function(a, b) { return (b.dmg || 0) > (a.dmg || 0) ? b : a; });
                    while (picks.length < 3) picks.push(Object.assign({}, best, {reused:true}));
                  }
                  return picks;
                };
                // Sub opponents have a random rank, so assume the highest one of that name.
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
                  var exact = subPool().filter(function(f) {
                    return f.n === selected.name &&
                      (selected.rank == null || Number(f.r) === Number(selected.rank)) &&
                      (selected.set == null || String(f.s) === String(selected.set));
                  });
                  return exact[0] || subPool().filter(function(f){return f.n === selected.name;})
                    .sort(function(a,b){return (b.r || 0) - (a.r || 0);})[0];
                };
                // One different Pokemon per opponent, maximising each one's share of the best power
                // available against that opponent. The boss counts a little more.
                window.__tagstarMatch = function(boss, subs) {
                  var foes = [boss].concat(subs);
                  while (foes.length < 3) foes.push(boss);
                  var cache = new Map();
                  var options = foes.map(function(f) {
                    if (!cache.has(f)) {
                      var list = [];
                      try {
                        list = window.__tagstarPicks(f, buildSeq(f)).filter(function(p){return !p.reused;});
                      } catch(e) {}
                      cache.set(f, list);
                    }
                    var found = cache.get(f);
                    return found.length ? found : [null];
                  });
                  var best = null, bestScore = -Infinity;
                  options[0].forEach(function(a) { options[1].forEach(function(b) { options[2].forEach(function(c) {
                    var used = {}, score = 0;
                    var rows = [a, b, c].map(function(p, i) {
                      if (!p) return {rand:true, foe:foes[i]};
                      var top = Math.max.apply(null, options[i].map(function(o){return o.dmg || 0;})) || 1;
                      var reused = !!used[p.c.n];
                      used[p.c.n] = true;
                      score += (i === 0 ? 1.2 : 1) * (p.dmg || 0) / top - (reused ? 10 : 0);
                      return Object.assign({}, p, {foe:foes[i], reused:reused, backup:false});
                    });
                    if (score > bestScore) { bestScore = score; best = rows; }
                  }); }); });
                  return best;
                };
                window.__tagstarSync = function(id) {
                  try {
                    if (id && BOSSES.some(function(b){return b.id === id;})) {
                      setBoss(id, false);
                      renderAll();
                      if (typeof save === 'function') save();
                    }
                    var boss = BOSSES.find(function(b){return b.id === bossId;});
                    if (!boss) return null;
                    var seq = buildSeq(boss);
                    var supportFoes = null;
                    if (typeof tbMode === 'function' && tbMode() && typeof tbTrainer === 'function') {
                      var trainer = tbTrainer();
                      supportFoes = trainer.start.map(function(id){return SUBBY.get(id);});
                      supportFoes.push(SUBBY.get(trainer.rep));
                    }
                    // "type×multiplier" of one attack type against the boss, or empty when the type is unknown.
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
                    var subs = (window.__tagstarSubs || []).map(window.__tagstarFoe).filter(Boolean);
                    var rows = subs.length && owned && owned.size ? window.__tagstarMatch(boss, subs)
                      : window.__tagstarPicks(boss, seq);
                    var turns = rows.map(function(r, i) {
                      var c = r && r.c ? r.c : {};
                      var move = r && r.move ? r.move : {};
                      var artKey = c.s + '-' + c.r + '-' + c.n;
                      var imageUrl = TAGART.indexOf(artKey) >= 0 ? 'https://shootdoy.github.io/stardust-lab/art/' + encodeURIComponent(artKey) + '.webp?v=db94b25ae7a6' : '';
                      return {
                        turn:i+1, name:c.n || '랜덤 태그', rank:c.r || '', imageUrl:imageUrl,
                        move:move.n || '', gimmick:(move.tagx || (r && r.mega ? '메가진화' : '')),
                        damage:Math.round((r && r.dmg) || 0), random:!!(r && r.rand), reused:!!r.reused, backup:!!r.backup,
                        eff:effLabel(move.t || move.type, r.foe), foe:r.foe ? r.foe.n : ''
                      };
                    });
                    return JSON.stringify({
                      bossId:bossId, boss:boss.n, rank:boss.r,
                      types:(boss.t || []).join(' / '), turns:turns,
                      // Attack types the source's own chart rates above 1x against this boss, strongest first.
                      weak:['노말','불꽃','물','풀','전기','얼음','격투','독','땅','비행','에스퍼','벌레','바위','고스트','드래곤','악','강철','페어리']
                        .map(function(t){return {t:t, m:typeof eff === 'function' ? eff(t, boss.t) : 1};})
                        .filter(function(x){return x.m > 1;})
                        .sort(function(a,b){return b.m - a.m;})
                        .map(function(x){return x.t + '×' + (Math.round(x.m * 10) / 10);}).join(' '),
                      bossImageUrl: TAGART.indexOf(boss.s + '-' + boss.r + '-' + boss.n) >= 0 ? 'https://shootdoy.github.io/stardust-lab/art/' + encodeURIComponent(boss.s + '-' + boss.r + '-' + boss.n) + '.webp?v=db94b25ae7a6' : '',
                      support: supportBest.map(function(s){return {eff:s.eff,name:s.name,type:s.type,move:s.move,score:s.score,imageBase64:SUPIMG[s.name] || ''};}),
                      supportRank: supportList,
                      tickets: supportList.map(function(s){return {name:s.name,move:s.move,imageBase64:SUPIMG[s.name] || ''};}),
                      supportMode: supportFoes ? '상대 3+1 기준' : '보스 약점 기준',
                      ownedCount:owned ? owned.size : 0,
                      ko2:!!seq.ko2, risky:!!seq.risky, failed:!!seq.failed
                    });
                  } catch(e) { return JSON.stringify({error:String(e)}); }
                };
                if (!window.__tagstarQrWatch) {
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
                var subRows = subPool().filter(function(f){return f.n && f.s && f.r;})
                  .map(function(f){var key=f.s+'-'+f.r+'-'+f.n;return {
                    name:f.n, rank:Number(f.r)||0, set:String(f.s || '1'),
                    imageUrl:TAGART.indexOf(key)>=0 ? 'https://shootdoy.github.io/stardust-lab/art/'+encodeURIComponent(key)+'.webp?v=db94b25ae7a6' : ''
                  };});
                var uniqueSubRows = [], seenSubRows = {};
                subRows.sort(function(a,b){return a.name.localeCompare(b.name,'ko') || b.rank-a.rank || a.set.localeCompare(b.set);})
                  .forEach(function(f){var k=f.name+'|'+f.rank+'|'+f.set;if(!seenSubRows[k]){seenSubRows[k]=true;uniqueSubRows.push(f);}});
                TagstarAndroid.onSubList(JSON.stringify(uniqueSubRows));
                return window.__tagstarSync(null);
              } catch(e) { return null; }
            })();
        """.trimIndent()
        webView.evaluateJavascript(subsScript() + script) { result ->
            if (result == null || result == "null") {
                retryCount++
                if (retryCount < 20) handler.postDelayed({ installSourceBridge() }, 1000)
                else status.text = "원본 계산 엔진을 불러오지 못했습니다. 인터넷 연결을 확인하세요."
                return@evaluateJavascript
            }
            sourceReady = true
            handler.removeCallbacks(watchSource)
            handler.postDelayed(watchSource, 2000)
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

    private data class SubPokemon(val name: String, val rank: Int, val set: String, val imageUrl: String)
    private val subPokemon = mutableListOf<SubPokemon>()

    private fun savedSub(slot: Int): JSONObject? {
        val raw = getSharedPreferences("tagstar", MODE_PRIVATE).getString("sub$slot", "").orEmpty()
        if (raw.isBlank()) return null
        return try {
            if (raw.startsWith("{")) JSONObject(raw) else JSONObject().put("name", raw)
        } catch (_: Exception) { JSONObject().put("name", raw) }
    }

    private fun subsScript(): String {
        val chosen = JSONArray()
        listOfNotNull(savedSub(1), savedSub(2)).forEach { chosen.put(it) }
        return "window.__tagstarSubs=$chosen;"
    }

    private fun pickSub(slot: Int, button: Button) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("서브 $slot 선택")
            .setNegativeButton("닫기", null)
            .create()

        val picker = WebView(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            addJavascriptInterface(object {
                @JavascriptInterface
                fun select(name: String, rank: Int, set: String) {
                    runOnUiThread {
                        val selected = JSONObject().put("name", name).put("rank", rank).put("set", set)
                        getSharedPreferences("tagstar", MODE_PRIVATE).edit()
                            .putString("sub$slot", selected.toString()).apply()
                        button.text = subLabel(slot)
                        updateWidgets()
                        dialog.dismiss()
                        syncCurrent()
                    }
                }

                @JavascriptInterface
                fun clear() {
                    runOnUiThread {
                        getSharedPreferences("tagstar", MODE_PRIVATE).edit().remove("sub$slot").apply()
                        button.text = subLabel(slot)
                        updateWidgets()
                        dialog.dismiss()
                        syncCurrent()
                    }
                }
            }, "SubPicker")

            val cards = subPokemon.joinToString("") { p ->
                val safeName = JSONObject.quote(p.name)
                val safeSet = JSONObject.quote(p.set)
                val safeUrl = JSONObject.quote(p.imageUrl)
                val rankLabel = if (p.rank > 0) "★${p.rank}" else "레귤러"
                val bg = if (p.imageUrl.isNotBlank())
                    "linear-gradient(0deg,rgba(10,8,30,.88),rgba(10,8,30,0) 72%),url($safeUrl)"
                else "linear-gradient(135deg,#35456c,#171c35)"
                """<button class="pokemon" style="background-image:$bg" data-name="${p.name.lowercase()}" onclick='SubPicker.select($safeName,${p.rank},$safeSet)'>
                   <span class="rank">$rankLabel</span><span class="caption"><b>${p.name}</b><small>${p.set}탄</small></span></button>"""
            }
            val html = """
                <!doctype html><html lang="ko"><meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                *{box-sizing:border-box}body{margin:0;padding:14px;background:#28185f;color:#fff;font-family:sans-serif}
                .hint{font-size:12px;color:#c8c0e2;margin:3px 2px 12px}
                #grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}
                .pokemon{position:relative;height:146px;min-width:0;overflow:hidden;border:1px solid #7569a6;border-radius:15px;background-color:#202447;background-size:cover;background-position:center;padding:0;text-align:center;color:white}
                .rank{position:absolute;top:9px;left:9px;padding:5px 9px;border-radius:8px;background:#ffb43d;color:#20143f;font-size:14px;font-weight:900;box-shadow:0 2px 5px #0005}
                .caption{position:absolute;left:4px;right:4px;bottom:9px;display:flex;flex-direction:column;gap:3px;text-shadow:0 2px 4px #000}
                .caption b{font-size:17px}.caption small{font-size:12px;color:#ff8fb7;font-weight:800}
                #none{display:none;padding:22px;text-align:center;color:#d8d1ed}
                .clear{width:100%;margin:0 0 12px;padding:10px;border:1px solid #796cb0;border-radius:9px;background:#392875;color:#fff;font-size:14px}
                </style>
                <button class="clear" onclick="SubPicker.clear()">서브 선택 해제</button>
                <div class="hint">포켓몬 이미지와 성급을 확인하고 선택하세요.</div>
                <div id="grid">$cards</div><div id="none">검색 결과가 없습니다.</div>
                <script>
                function filterCards(value){const q=(value||'').trim().toLowerCase();let n=0;
                document.querySelectorAll('.pokemon').forEach(e=>{const ok=e.dataset.name.includes(q);e.style.display=ok?'':'none';if(ok)n++});
                document.getElementById('none').style.display=n?'none':'block';}
                </script></html>
            """.trimIndent()
            loadDataWithBaseURL("https://shootdoy.github.io/stardust-lab/", html, "text/html", "UTF-8", null)
        }

        // 검색 입력은 WebView HTML input 대신 네이티브 EditText로 제공한다.
        // 삼성 키보드/Gboard에서 IME 포커스가 확실히 전달되며, 입력값만 WebView 카드 필터에 전달한다.
        val searchInput = android.widget.EditText(this).apply {
            hint = "포켓몬 이름 검색"
            textSize = 16f
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(18, 12, 18, 12)
            isFocusable = true
            isFocusableInTouchMode = true
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    picker.evaluateJavascript("filterCards(${JSONObject.quote(s?.toString().orEmpty())})", null)
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        val content = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(10, 6, 10, 6)
            addView(searchInput, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_DIP, 52f, resources.displayMetrics
                ).toInt()
            ))
            addView(picker, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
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
        searchInput.requestFocus()
        searchInput.postDelayed({
            if (dialog.isShowing) {
                searchInput.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                    ?.showSoftInput(searchInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }, 200)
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
                val damageText = if (damage > 0) " · 화력 $damage" else ""
                lines.add("${i + 1}턴  $name$rankText$moveText$gimmickText$damageText")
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
            if (popup && bossId == pickedBossId) finish()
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
            status.text = "QR 저장 실패: ${e.message ?: "알 수 없는 오류"}"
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
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup) =
                super.getView(position, convertView, parent).also { (it as TextView).setTextColor(Color.WHITE) }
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
            addView(card)
        }
    }

    // A boss picked in the popup must survive returning to the full app.
    override fun onResume() {
        super.onResume()
        val savedId = getSharedPreferences("tagstar", MODE_PRIVATE).getString("bossId", null)
        if (sourceReady && !popup && !savedId.isNullOrBlank()) syncBoss(savedId)
    }

    private fun updateWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, RecommendationWidgetProvider::class.java))
        RecommendationWidgetProvider().onUpdate(this, manager, ids)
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
                        item.optString("name"),
                        item.optInt("rank", 0),
                        item.optString("set", "1"),
                        item.optString("imageUrl")
                    ))
                }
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
        super.onDestroy()
    }
}

private const val NO_SUB = "없음"
