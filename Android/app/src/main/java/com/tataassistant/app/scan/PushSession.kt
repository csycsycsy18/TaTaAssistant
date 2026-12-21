package com.tataassistant.app.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import com.tataassistant.app.campaign.*
import kotlinx.coroutines.*
import kotlin.math.abs

internal class PushSession(private val service:ArrowService){
    private data class PendingPlacement(val move: Move, val ink: Int, val brightness: Int, val tile:IntArray, val digits:IntArray)
    private fun tile(b:Bitmap,s:Spot)=IntArray(169){i->b.getPixel(s.x+i%13*2-12,s.y+i/13*2-12)}
    private fun digits(b:Bitmap)=IntArray(36*20){i->
        val c=b.getPixel(158+i%36,843+i/36)
        if((c shr 16 and 255)>185 && (c shr 8 and 255)>185 && (c and 255)>185)1 else 0
    }
    private val review=java.util.ArrayDeque<Bitmap>()
    private fun forgetReview(){
        while(review.isNotEmpty())review.removeFirst().recycle()
    }
    private fun rememberTray(frame:Bitmap){
        if(review.size>=20)review.removeFirst().recycle()
        review.addLast(Bitmap.createBitmap(frame,0,875,592,228))
    }
    private fun saveReview(reason:String){
        runCatching {
            val folder=java.io.File(service.filesDir,"push-review")
            folder.mkdirs()
            review.forEachIndexed { index, image ->
                java.io.File(folder,"tray-$index.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
            }
            java.io.File(folder,"missing.txt").writeText("$reason 卡栏截图数量=${review.size}")
        }.onFailure { android.util.Log.w("TataPush","卡栏记录失败",it) }
    }
    private var saved=false
    private fun record(b:Bitmap,reason:String){
        if(saved || !service.isForeground(game))return
        saved=true
        runCatching {
            java.io.File(service.filesDir,"push-last.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}
            java.io.File(service.filesDir,"push-last.txt").writeText(reason)
        }.onFailure { android.util.Log.w("TataPush","诊断保存失败",it) }
    }
    private val game="com.lilithgame.pgame.android.cn"
    private val trayCnn=TrayCnn(service)
    private val hud=LiveStageReader(service)
    private val store=CampaignStore(service)
    private val rewardTrack=RewardTrack(service)
    private val setupControls=BoardSetupControls(service)
    private val anchors=mapOf("fail-alt" to Spot(98,169),"retry-alt" to Spot(81,557),"fail" to Spot(98,169),"retry" to Spot(81,557),"win" to Spot(103,200),
        "live-title" to Spot(97,202), "live-continue" to Spot(210,595),
        "reward-title" to Spot(97,202), "reward-continue" to Spot(210,595),
        "continue" to Spot(177,591),"boss" to Spot(108,565),"map-start" to Spot(108,565))
    private val controls=anchors.keys.associateWith {name->service.assets.open("push-controls/$name.png").use{BitmapFactory.decodeStream(it)}}
    private fun matches(b:Bitmap,name:String):Boolean{
        val t=controls.getValue(name)
        val a=anchors.getValue(name)
        var sum=0
        var samples=0
        for(y in 0 until t.height step 2)for(x in 0 until t.width step 2){
            val p=t.getPixel(x,y)
            val q=b.getPixel(2*(a.x+x),2*(a.y+y))
            for(k in 0..16 step 8){sum+=abs((p shr k and 255)-(q shr k and 255));samples++}
        }
        return sum < samples * 19
    }
    suspend fun run(){
        var stage:Pair<Int,Int>?=null
        var board:PushBoard?=null
        var fighting=false
        var defeats=0
        val formationFailures=mutableMapOf<Map<Int,String>,Int>()
        var failureStage:Pair<Int,Int>?=null
        var nativeRun=false

        var previous=""
        var previousStage:Pair<Int,Int>?=null
        val retries=IntArray(25)
        var pending:PendingPlacement?=null
        var observedMove:Move?=null
        val confirmed=mutableSetOf<Int>()
        var traySearch=CardTraySearch()
        var lastTarget:Map<Int,String>?=null
        var clearPending=false
        var waitingForEmpty=false
        var waitSince=SystemClock.elapsedRealtime()
        var entered=false
        var expectedRetry=false
        var awaitStartExit=false

        var actionKey=""
        var actionAttempts=0
        var lastActionAt=0L
        var captureMisses=0
        var readingSince=0L
        var savedStageFailure=false
        var observedPage=""
        var pageSince=0L
        fun pageAge(key:String):Long {
            val now=SystemClock.elapsedRealtime()
            if(observedPage!=key){observedPage=key;pageSince=now}
            return now-pageSince
        }
        fun note(text: String) {
            if (ArrowService.liveStatus.value == text) return
            ArrowService.liveStatus.value = text
            android.util.Log.i("TataPush", text)
        }
        note("请切到游戏，助手会根据当前画面继续推关")
        try{
            while(true){
                delay(420)
                val elapsed=SystemClock.elapsedRealtime()-waitSince
                check((nativeRun && fighting && !awaitStartExit) || elapsed<if(fighting)240000 else 65000){"等待游戏画面超时（最近状态：${observedPage.ifEmpty { "等待进入游戏" }}，${actionKey.ifEmpty { "尚未点击按钮" }}）"}
                if(!service.isForeground(game)){
                    check(!entered){"游戏已离开前台"}
                    previous=""
                    observedMove=null
                    continue
                }
                if (!entered) {
                    entered = true
                    note("游戏已在前台，正在读取第一张画面")
                }
                val raw = try {
                    withTimeoutOrNull(5000) { service.captureFrame() }
                } catch(e:IllegalStateException) {
                    if(!service.isForeground(game) || captureMisses>=2)throw e
                    null
                }
                if(raw==null){
                    check(++captureMisses<=2){"连续三次截屏失败，请检查无障碍服务"}
                    previousStage=null
                    previous=""
                    observedMove=null
                    note("截屏暂时失败，正在重试 $captureMisses/2")
                    delay(500)
                    continue
                }
                captureMisses=0
                val b=Bitmap.createScaledBitmap(raw,592,1280,true)
                val w=raw.width
                val h=raw.height

                fun stable(key:String):Boolean{val ok=previous==key;previous=key;return ok}
                suspend fun act(from:Spot,to:Spot=from,retry:Int=0){
                    currentCoroutineContext().ensureActive()
                    check(service.isForeground(game) && service.performPushGesture(game,from,to,w,h,retry)){"手势未完成"}
                    previous=""
                    waitSince=SystemClock.elapsedRealtime()
                    delay(260)
                }
                suspend fun clickPage(key:String, point:Spot):Boolean {
                    if(actionKey!=key){actionKey=key;actionAttempts=0}
                    if(actionAttempts>0 && SystemClock.elapsedRealtime()-lastActionAt<2200)return false
                    if(!stable("button:$key"))return false
                    check(actionAttempts<3){"$key 已点击 3 次，页面仍未切换"}
                    actionAttempts++
                    note("$key，第 $actionAttempts 次点击，等待页面切换")
                    act(point)
                    lastActionAt=SystemClock.elapsedRealtime()
                    return true
                }
                try{
                    val setup = setupControls.setupButtons(b)
                    if (!setup) {
                        readingSince=0L
                        previousStage = null
                        observedMove = null
                        traySearch.forgetObservation()
                        val reward = rewardTrack.action(b)
                        val victory = setupControls.victoryButtons(b) ||
                            ((matches(b,"live-title") || matches(b,"reward-title") || matches(b,"win")) &&
                                (matches(b,"live-continue") || matches(b,"reward-continue") || matches(b,"continue")))
                        val wide = setupControls.wideButton(b)
                        val action = when {
                            reward != null -> reward
                            (matches(b,"fail") || matches(b,"fail-alt")) && (matches(b,"retry") || matches(b,"retry-alt")) -> "失败后重试" to Spot(212,1140)
                            victory -> "胜利继续" to Spot(464,1205)
                            matches(b,"boss") -> "挑战首领" to Spot(296,1154)
                            wide || matches(b,"map-start") -> "章节地图开始战斗" to Spot(296,1154)
                            else -> null
                        }
                        if (action == null) {
                            previous = ""
                            if (pageAge("等待页面") >= 3000) {
                                if(!fighting && pageAge("等待页面")>10000)record(b,"未识别页面 $stage $actionKey")
                                awaitStartExit = false
                                if (!fighting) note("正在等待布阵、挑战、结算或领奖画面")
                            }
                            continue
                        }
                        val (key, point) = action
                        pageAge(key)
                        if (!clickPage(key, point)) continue
                        // Invalidate the old screen only. Preserve the last verified formation for reuse.
                        stage = null
                        board = null
                        pending = null
                        fighting = false
                        awaitStartExit = false
                        expectedRetry = key == "失败后重试"
                        if (victory || reward != null) {
                            defeats = 0
                            failureStage = null
                            formationFailures.clear()
                        }
                        continue
                    }

                    if(readingSince==0L)readingSince=SystemClock.elapsedRealtime()
                    val detected = hud.readStageGlyphs(b) ?: hud.retryHeader(raw)
                    if (detected == null) {
                        previousStage = null
                        previous = ""
                        pageAge("布阵页读取关卡")
                        val unreadMs=SystemClock.elapsedRealtime()-readingSince
                        if(unreadMs>6000 && !savedStageFailure){
                            saved=false
                            record(b,"布阵页关卡号未识别 $stage $actionKey")
                            savedStageFailure=true
                        }
                        check(unreadMs<65000){"布阵页关卡读数不稳定，已保存截图"}
                        note("已识别布阵按钮，正在复读原图关卡号")
                        continue
                    }
                    savedStageFailure=false
                    val repeated = detected == previousStage
                    previousStage = detected
                    if (!repeated) note("已读到 ${detected.first}-${detected.second} 布阵页，正在确认画面")
                    pageAge("布阵:$detected")
                    if(!repeated)continue
                    readingSince=0L

                    if (awaitStartExit && detected == stage) {
                        if (elapsed < 2200) continue
                        val plan = board
                        val ready = plan != null && confirmed == plan.target.keys && setupControls.isFull(b) &&
                            confirmed.all { plan.slotInk(b,it)>13 }
                        if (ready) {
                            clickPage("第${detected.first}章第${detected.second}关开始战斗",Spot(462,1216))
                        } else if (elapsed>12000) {
                            error("第${detected.first}章第${detected.second}关开战后仍在布阵页，无法复核阵容或按钮")
                        }
                        continue
                    }
                    // A recognized setup screen after leaving the last one is a new entry, even
                    // when the game's auto-battle left the previous fight marked as running.
                    val returnedFromBattle = fighting
                    if (returnedFromBattle) {
                        fighting=false
                        awaitStartExit=false
                        actionKey=""
                        waitSince=SystemClock.elapsedRealtime()
                    }
                    if(expectedRetry){
                        if(failureStage!=detected) formationFailures.clear()
                        lastTarget?.let { formationFailures[it]=(formationFailures[it] ?: 0)+1 }
                        defeats=if(failureStage==detected) defeats+1 else 1
                        failureStage=detected
                    }
                    if (expectedRetry || detected != stage || returnedFromBattle) {
                        actionKey = ""
                        waitSince = SystemClock.elapsedRealtime()
                        val retryFailures = if (expectedRetry) formationFailures.toMap() else emptyMap()
                        val retryCount = if (expectedRetry) defeats else 0
                        val saved = service.lastVerifiedFormation
                        val formationStart = withContext(Dispatchers.IO) {
                            store.formationStart(detected.first, detected.second)
                        }
                        val rangePlan = saved?.takeIf {
                            !expectedRetry && detected.first == it.stage.first &&
                                detected.second >= it.stage.second &&
                                (formationStart == null || formationStart <= it.stage.second)
                        }?.plan
                        val currentPlan = rangePlan ?: withContext(Dispatchers.IO) {
                            store.loadPushBoard(detected.first, detected.second, retryFailures, retryCount)
                        }
                        forgetReview()
                        board = currentPlan
                        val sameFormation = rangePlan != null || expectedRetry && saved?.plan?.target == currentPlan.target ||
                            saved?.stage == detected && saved.plan.target == currentPlan.target
                        val midRange = !expectedRetry && formationStart != null && formationStart < detected.second
                        val reuse = (sameFormation || midRange) && setupControls.isFull(b) &&
                            currentPlan.target.keys.all { currentPlan.slotInk(b, it) > 13 }
                        retries.fill(0)
                        confirmed.clear()
                        if (reuse) confirmed.addAll(currentPlan.target.keys)
                        clearPending = !reuse
                        waitingForEmpty = false
                        traySearch = CardTraySearch()
                        observedMove = null
                        stage = detected
                        pending = null
                        waitSince = SystemClock.elapsedRealtime()
                        val label = "${detected.first}-${detected.second}"

                        note(if (reuse) "$label 已核对满阵站位，沿用当前阵容" else "$label 按当前攻略布阵")
                    }
                    fighting=false;expectedRetry=false
                    val plan=requireNotNull(board)
                    val label="${detected.first}-${detected.second}"
                    val landing=pending
                    if(landing!=null){
                        val (move, beforeInk, brightness)=landing
                        val after=tile(b,move.to)
                        val changed=after.indices.count { i ->
                            (0..16 step 8).any { k -> abs((after[i] shr k and 255)-(landing.tile[i] shr k and 255))>48 }
                        }
                        val counter=digits(b)
                        val evidence=LandingEvidence(plan.slotInk(b,move.slot)-beforeInk,changed,
                            counter.indices.count { counter[it]!=landing.digits[it] },
                            plan.isCheckedCard(b,move.from),brightness-plan.cardBrightness(b,move.from))
                        if(!evidence.accepted()){
                            if(elapsed>=2500 && evidence.retryEmpty(beforeInk,setupControls.isFull(b),retries[move.slot])){
                                if(!stable("emptyLanding:$label:${move.slot}"))continue
                                retries[move.slot]++
                                note("$label 落点仍为空，重新找卡（${retries[move.slot]}/2）")
                                pending=null
                                observedMove=null
                                previous=""
                                traySearch=CardTraySearch()
                                forgetReview()
                                continue
                            }
                            if(elapsed>2200)note("$label 复核落点 第${move.slot/5+1}行第${move.slot%5+1}列 $evidence")
                            if(elapsed>=8000){saved=false;record(b,"$label $move $evidence retries=${retries[move.slot]}")}
                            check(elapsed<8000){"$label 未确认第${move.slot/5+1}行第${move.slot%5+1}列的落点（已确认 ${confirmed.size}/${plan.target.size}）"}
                            previous=""
                            continue
                        }
                        if(!stable("landed:${move.slot}"))continue
                        confirmed.add(move.slot)
                        pending=null
                        traySearch.forgetObservation()
                    }
                    if(waitingForEmpty){
                        service.lastVerifiedFormation = null
                        if(!setupControls.isEmpty(b)){
                            check(elapsed<8000){"$label 未确认上阵数量归零，已暂停"}
                            previous=""
                            continue
                        }
                        if(!stable("empty:$label"))continue
                        waitingForEmpty=false
                    }
                    if(!clearPending && confirmed.size==plan.target.size && setupControls.isFull(b) &&
                        confirmed.all{plan.slotInk(b,it)>13}){
                        clearPending=false
                        val button = setupControls.battleButton(b)

                        when (button) {
                            BoardSetupControls.BattleButton.AUTO -> nativeRun=true
                            BoardSetupControls.BattleButton.UNKNOWN -> note("已确认布阵页和满阵，使用右下角黄色按钮")
                            BoardSetupControls.BattleButton.START -> Unit
                        }
                        note("$label 阵容已核对，战斗中（本关失败 $defeats 次）")

                        if(!clickPage("第${detected.first}章第${detected.second}关开始战斗",Spot(462,1216)))continue
                        service.lastVerifiedFormation = ArrowService.VerifiedFormation(detected, plan)
                        lastTarget = plan.target
                        fighting=true;awaitStartExit=true;continue
                    }
                    if(confirmed.size==plan.target.size && !clearPending){
                        check(elapsed<8000){"$label 目标均已放置，但上阵数量或棋盘未能复核"}
                        continue
                    }
                    if(clearPending){
                        if(!stable("clear:$label"))continue
                        service.lastVerifiedFormation = null
                        if(!setupControls.isEmpty(b)){
                            check(setupControls.canClear(b)){"$label 未识别到全部下阵按钮，已暂停"}
                            note("$label 正在全部下阵")
                            act(Spot(548,714))
                            waitingForEmpty=true
                        }
                        retries.fill(0)
                        confirmed.clear()
                        clearPending=false
                        if(waitingForEmpty)continue
                    }
                    val page=traySearch.snapshot(b)
                    if(!traySearch.isSettled(page)){
                        previous=""
                        continue
                    }
                    if(!traySearch.scanning){
                        if(traySearch.reachedEdge(page)){
                            traySearch.beginScan()
                        }else{
                            traySearch.beforeSwipe(page)
                            note("$label 正在返回卡栏开头")
                            act(Spot(140,972),Spot(480,972))
                            continue
                        }
                    }
                    val missing=plan.target.filterKeys{it !in confirmed}
                    val move=withContext(Dispatchers.Default){plan.nextCard(b,missing,if(traySearch.reviewing)trayCnn else null)}
                    if(move!=null){
                        val earlier=observedMove
                        observedMove=move
                        if(earlier?.species!=move.species || earlier.slot!=move.slot ||
                            earlier.from.y!=move.from.y || abs(earlier.from.x-move.from.x)>12)continue
                        val ink=plan.slotInk(b,move.slot)
                        val brightness=plan.cardBrightness(b,move.from)
                        note("$label 已确认 ${confirmed.size}/${plan.target.size}，正在摆放下一只")
                        if(service.isForeground(game)) runCatching {
                            val strip=Bitmap.createBitmap(b,0,875,592,228)
                            try { java.io.File(service.filesDir,"push-before.png").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG,100,it) } }
                            finally { strip.recycle() }
                        }
                        act(move.from,move.to,retries[move.slot])
                        pending=PendingPlacement(move,ink,brightness,tile(b,move.to),digits(b))
                        // The current page changed because of placement, not scrolling.
                        traySearch.placementCompleted()
                    }else{
                        observedMove=null
                        if(traySearch.reviewing)rememberTray(b)
                        if(traySearch.confirmEdge(page)){
                            if(traySearch.reviewing){
                                saveReview("$label 已确认 ${confirmed.size}/${plan.target.size}，缺少 ${plan.missingNames(confirmed)}")
                            }
                            check(!traySearch.reviewing){
                                "$label 卡栏已复查，确认 ${confirmed.size}/${plan.target.size} 只。待确认 ${plan.missingNames(confirmed)}"
                            }
                            traySearch.beginReview()
                        }
                        android.util.Log.d("TataPush", "$label 卡栏${if(traySearch.reviewing) "反向复查" else "顺序查找"} "
                            + "${confirmed.size}/${plan.target.size} 待确认 ${plan.missingNames(confirmed)}")
                        traySearch.beforeSwipe(page)
                        note("$label 已确认 ${confirmed.size}/${plan.target.size}，"
                            + if(traySearch.reviewing) "正在复查漏过的卡牌" else "继续向后查找")
                        if(traySearch.reviewing) act(Spot(246,972),Spot(395,972)) else act(Spot(425,972),Spot(205,972))
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){if(!e.message.orEmpty().contains("的落点"))saved=false;record(b,"$stage $observedPage ${e.message}");throw e}finally{if(raw!==b)raw.recycle();b.recycle()}
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("TataPush", "推关暂停：${e.localizedMessage}")
            throw e
        }finally{trayCnn.close();forgetReview();rewardTrack.release();controls.values.forEach{it.recycle()}}
    }
}