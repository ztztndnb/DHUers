package com.dhuers.app.ui.xuexitong

import android.graphics.BitmapFactory
import com.dhuers.app.ui.theme.cds.CdsIcons
import com.dhuers.app.ui.theme.cds.CdsRadius
import com.dhuers.app.ui.theme.cds.CdsType
import com.dhuers.app.ui.theme.cds.CdsSpace
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhuers.app.data.xuexitong.Question
import com.dhuers.app.data.xuexitong.ImageNormalizer
import com.dhuers.app.data.xuexitong.WorkPage
import com.dhuers.app.data.xuexitong.WorkPageStore
import com.dhuers.app.data.xuexitong.WorkSign
import com.dhuers.app.data.xuexitong.WorkSignStore
import com.dhuers.app.data.xuexitong.WorkSubmitter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dhuers.app.ui.common.AppAlertDialog

/**
 * 「上传图片作答」面板。
 *
 * 为什么做成原生而不是让用户在网页里点：
 *   学习通网页版作答页在手机上要来回缩放、图片选择器还会被各种 ROM 拦截，
 *   而交卷本质只是一个表单 POST。把签名从 WebView 抄出来之后，
 *   原生就能自己上传图片 + 交卷，体验干净得多。
 *
 * ★ 重要前提：签名（enc/standardEnc/answerId/cpi）必须先在 WebView 里打开一次
 *   作答页抄下来。没有签名时这里会明确提示「先去作答页激活」，
 *   而不是让用户点了之后收到一个服务端报错。
 *
 * ★ 提交粒度是「整份作业」：学习通一次收全部题目答案，
 *   没填的题按空答案处理。所以面板里会明确写这句话。
 */
@Composable
fun WorkUploadDialog(
    workId: String,
    questions: List<Question>,
    cookieJson: String,
    /** 详情页 URL，签名抄不到时从它兜底解析 */
    detailUrl: String,
    onDismiss: () -> Unit,
    /** 提交成功后回调，用于刷新详情 */
    onSubmitted: () -> Unit,
    /** 这份作业是否已经交过（决定标题与提示措辞） */
    submittedAlready: Boolean = false,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // 题号 → 已选图片 URI
    val picked = remember { mutableStateMapOf<Int, List<Uri>>() }
    var submitting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // 当前正在为哪道题选图：ActivityResult 回调里要知道把图落到哪题
    var pendingQuestion by remember { mutableStateOf<Int?>(null) }

    // 签名：先读本地存的，没有就从 URL 析一次。
    // 用 mutableStateOf 而不是 remember 常量：用户点「自动获取签名」后
    // 需要让它立即刷新，而不是等面板关掉重开。
    var sign by remember(workId) {
        mutableStateOf(WorkSignStore(ctx).load(workId) ?: WorkSign.fromUrl(detailUrl))
    }
    // 交卷/上传真正需要的表单字段：从作答页 HTML 解析出来。
    //
    // 来源有两条，优先级从高到低：
    //   ① WorkPageStore 里按 workId 存的作答页 HTML（WorkRepository 抓取时自动存）
    //   ② 从 detailUrl 现场解析（workId 对不上时兜底）
    var page by remember(workId) {
        mutableStateOf(
            WorkPageStore(ctx).load(workId, detailUrl)
                ?: WorkPageStore(ctx).loadAny(detailUrl)
        )
    }
    // 自动抓取签名的进行中标记
    var harvesting by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        val target = pendingQuestion ?: return@rememberLauncherForActivityResult
        pendingQuestion = null
        picked[target] = (picked[target].orEmpty() + uris).take(6)
    }

    /**
     * 自动获取签名。
     *
     * 用户在面板里点一下，就自己打开作答页让 WebView 把隐藏 input 抄回来，
     * 抄完自动关掉 WebView 并从本地存储重新读一次签名 —— 不需要用户
     * 记住「先点去作答再回来」这个顺序。
     *
     * 通过 ActivityResult 回调判断「WebView 已经关掉、可以读结果了」。
     */
    val signLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        // WebView 关了 → 从存储里重读（WebView 在 onPageFinished 已经写好了）
        val loaded = WorkSignStore(ctx).load(workId)
        val loadedPage = WorkPageStore(ctx).load(workId, detailUrl)
            ?: WorkPageStore(ctx).loadAny(detailUrl)
        if (loaded != null && loaded.isComplete) {
            sign = loaded
            page = loadedPage
            error = null
            status = if (loadedPage != null && loadedPage.canUpload)
                "已获取作答参数，可以提交了"
            else
                "签名已获取，但没解析出上传凭证；若提交失败请再抓一次"
        } else {
            // 兜底：可能页面还没跳到 dowork，让用户再点一次
            error = "没抄到签名。请确认作答页已经完全加载（能看到题目和输入框）后重试。"
        }
        harvesting = false
    }

    fun harvestSign() {
        harvesting = true
        error = null
        status = "正在打开作答页获取签名…"
        signLauncher.launch(XuexitongWebActivity.intentFor(ctx, detailUrl, harvest = true))
    }

    fun submit() {
        error = null
        val pickedMap = picked.filterValues { it.isNotEmpty() }
        if (pickedMap.isEmpty()) {
            error = "先给至少一道题选择图片"
            return
        }
        // 委托属性不能智能转换，先取到局部变量
        val pg = page
        if (pg == null || !pg.isComplete) {
            error = "缺少作答参数（${pg?.missing() ?: "全部"}）。点「自动获取签名」重新抓一次。"
            return
        }
        if (!pg.canUpload) {
            error = "缺少上传凭证（uploadUid / uploadEnc）。点「自动获取签名」重新抓一次。"
            return
        }
        val qidList = pg.questionIds.split(",").map { it.trim() }.filter { it.isNotBlank() }
        if (qidList.isEmpty()) {
            error = "作答页里没解析出题目 id，无法定位答案位置"
            return
        }

        submitting = true
        status = "正在上传图片…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val submitter = WorkSubmitter(cookieJson)

                    // UI 上是「第 N 题」，提交要的是 questionId。
                    // 按题号顺序映射：第 1 题 → qidList[0]，依此类推。
                    val answers = mutableMapOf<String, String>()
                    pickedMap.toSortedMap().forEach { (index, uris) ->
                        val qid = qidList.getOrNull(index - 1)
                            ?: throw IllegalStateException("第 $index 题在页面里找不到对应 id")
                        val imgs = uris.mapIndexed { i, uri ->
                            // 先规范化：转 JPEG + 旋转校正 + 最长边压到 1600，
                            // 并拿到真实像素宽高（写进 img 标签用）。
                            //
                            // ★ 规范化失败不能直接放弃上传：
                            //   少数图（HEIC、云端占位图、损坏文件）BitmapFactory 解不了，
                            //   但原始字节本身是好的、学习通能收。这时退回原图上传，
                            //   只是拿不到真实尺寸 —— 用 1200x1600 的保守占位值。
                            //   宁可尺寸不精确，也不能让整份作业传不上去。
                            val norm = ImageNormalizer.normalize(ctx, uri)
                            val upBytes: ByteArray
                            val upName: String
                            val upMime: String
                            val imgW: Int
                            val imgH: Int
                            if (norm != null) {
                                upBytes = norm.bytes
                                upName = "q${index}_$i.jpg"
                                upMime = "image/jpeg"
                                imgW = norm.width
                                imgH = norm.height
                            } else {
                                // 读原图原始字节（只对本次上传有效，不做任何转换）
                                upBytes = ctx.contentResolver.openInputStream(uri)
                                    ?.use { it.readBytes() }
                                    ?: throw IllegalStateException("读取图片失败（第 ${i + 1} 张）")
                                // 按真实魔数判断类型：原图可能是 JPEG / PNG / WEBP
                                val (m, e) = sniff(upBytes)
                                upName = "q${index}_$i.$e"
                                upMime = m
                                imgW = 1200
                                imgH = 1600
                            }
                            val url = submitter
                                .uploadImage(upBytes, upName, pg, upMime)
                                .getOrThrow()
                            // ★ 图片标签必须带**真实 width/height 属性**，只写 max-width 不够。
                            //
                            //   实测（2026-11-27，主人上传的作业对比）：
                            //     · 只写 style="max-width:100%" → 学习通只显示中间一条横带，
                            //       竖版 A4 照片上下全被裁，网页版同样；
                            //     · UE 对没有 width/height 属性的 img 不做重新测量，
                            //       高度塌成默认值，而容器宽度撑满 → 竖图必被裁。
                            //
                            //   所以要写 width="1200" height="1600" 这种真实像素值，
                            //   UE 按属性算出显示高度，两端都能完整显示。
                            //
                            //   尺寸声明之外再加 max-width:100%;height:auto，
                            //   宽度自适应容器、高度按原图比例计算，两边显示才一致。
                            ImageNormalizer.imgTag(url, imgW, imgH)
                        }
                        answers[qid] = imgs.joinToString("")
                    }

                    withContext(Dispatchers.Main) { status = "正在交卷…" }
                    submitter.submit(pg, answers).getOrThrow()
                    answers.size
                }
            }

            submitting = false
            result.onSuccess { n ->
                WorkSignStore(ctx).clear(workId)
                WorkPageStore(ctx).clear(workId)
                status = "已提交 $n 道题"
                onSubmitted()
                onDismiss()
            }.onFailure { e ->
                error = e.message ?: "提交失败"
                status = ""
            }
        }
    }

    AppAlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = {
            Text(
                if (submittedAlready) "修改图片答案" else "上传图片作答",
                fontSize = CdsType.title,
                fontWeight = FontWeight.Bold,
                color = NoticeInk,
            )
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                // 签名状态：这是用户唯一需要理解的前置条件，放最上面
                // 判据从「签名齐不齐」改成「表单齐不齐 + 上传凭证齐不齐」：
                // 签名只是 URL 层的定位信息，真正决定能不能提交的是
                // workRelationId / enc_work / token / uploadUid / uploadEnc。
                val readyToSubmit = page != null && page!!.isComplete && page!!.canUpload
                if (!readyToSubmit) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(NoticeDangerBg)
                            .padding(CdsSpace.md),
                    ) {
                        Text(
                            "缺作答参数（" +
                                (page?.missing()?.takeIf { it.isNotBlank() } ?: "uploadUid / uploadEnc") +
                                "）。这些只有作答页里才有，App 直连会被服务端拒。",
                            fontSize = CdsType.caption,
                            lineHeight = 17.sp,
                            color = NoticeDangerFg,
                        )
                        Spacer(Modifier.height(CdsSpace.sm))
                        // 一键获取：自己打开作答页、抄完自动回来刷新，不用用户记流程
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(CdsRadius.panel))
                                .background(NoticeBlue)
                                .clickable(enabled = !harvesting) { harvestSign() }
                                .padding(horizontal = CdsSpace.md, vertical = CdsSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (harvesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                                Spacer(Modifier.width(CdsSpace.xs))
                            }
                            Text(
                                if (harvesting) "正在获取…" else "自动获取签名",
                                fontSize = CdsType.bodySm,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                        Spacer(Modifier.height(CdsSpace.xs))
                        Text(
                            "会自动打开作答页，等题目加载出来后返回即可。",
                            fontSize = CdsType.caption,
                            lineHeight = 15.sp,
                            color = NoticeFaint,
                        )
                    }
                    Spacer(Modifier.height(CdsSpace.md))
                }

                Text(
                    if (submittedAlready)
                        "重新提交会覆盖上一次的答案；只改哪几道就传哪几道，" +
                            "没动的题保留原答案。"
                    else
                        "填写哪几道题就传哪几道题的图片；提交是整份作业一起交，" +
                            "没填的题按空答案处理。",
                    fontSize = CdsType.caption,
                    lineHeight = 17.sp,
                    color = NoticeMeta,
                )
                Spacer(Modifier.height(CdsSpace.md))

                questions.forEach { q ->
                    val uris = picked[q.index].orEmpty()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(CdsRadius.xl))
                            .background(NoticeBg)
                            .border(1.dp, NoticeHairline, RoundedCornerShape(CdsRadius.xl))
                            .padding(CdsSpace.md),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "第 ${q.index} 题",
                                fontSize = CdsType.bodySm,
                                fontWeight = FontWeight.Bold,
                                color = NoticeInk,
                            )
                            if (q.type.isNotBlank()) {
                                Spacer(Modifier.width(CdsSpace.xs))
                                Text(q.type, fontSize = CdsType.caption, color = NoticeMeta)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (uris.isEmpty()) "未选" else "${uris.size} 张",
                                fontSize = CdsType.caption,
                                color = if (uris.isEmpty()) NoticeFaint else NoticeBlue,
                            )
                        }

                        if (q.stem.isNotBlank()) {
                            Spacer(Modifier.height(CdsSpace.xs))
                            Text(
                                q.stem,
                                fontSize = CdsType.caption,
                                lineHeight = 16.sp,
                                color = NoticeSub,
                                maxLines = 3,
                            )
                        }

                        Spacer(Modifier.height(CdsSpace.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(CdsSpace.sm)) {
                            uris.forEach { uri ->
                                Box {
                                    // 注意：这里不能直接用 remember(uri) 缓存 Bitmap —— 
                                    // 它在 forEach 循环里，节点数会随选择变化，
                                    // Compose 会因为「循环内 remember 数量不固定」而崩溃。
                                    // 改成每次组合时同步解码：图片是本地缩略图，开销可接受。
                                    val bmp = runCatching {
                                        ctx.contentResolver.openInputStream(uri)?.use {
                                            BitmapFactory.decodeStream(it)?.asImageBitmap()
                                        }
                                    }.getOrNull()
                                    Box(
                                        Modifier
                                            .size(54.dp)
                                            .clip(RoundedCornerShape(CdsRadius.lg))
                                            .background(NoticeCapsule),
                                    ) {
                                        if (bmp != null) {
                                            Image(
                                                bmp, null,
                                                modifier = Modifier.fillMaxWidth(),
                                                contentScale = ContentScale.Crop,
                                            )
                                        }
                                    }
                                    // 单张删除：点右上角小叉
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .size(17.dp)
                                            .clip(RoundedCornerShape(CdsRadius.panel))
                                            .background(Color.Black.copy(alpha = 0.8f))
                                            .clickable {
                                                picked[q.index] =
                                                    picked[q.index].orEmpty() - uri
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            CdsIcons.Close, null,
                                            tint = Color.White,
                                            modifier = Modifier.size(11.dp),
                                        )
                                    }
                                }
                            }

                            if (uris.size < 6) {
                                Box(
                                    Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(CdsRadius.lg))
                                        .background(NoticeCapsule)
                                        .clickable {
                                            pendingQuestion = q.index
                                            picker.launch("image/*")
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        CdsIcons.AddPhotoAlternate, "选择图片",
                                        tint = NoticeBlue, modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(CdsSpace.sm))
                }

                if (status.isNotBlank()) {
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(status, fontSize = CdsType.caption, color = NoticeBlue)
                }
                if (error != null) {
                    Spacer(Modifier.height(CdsSpace.xs))
                    Text(
                        error.orEmpty(),
                        fontSize = CdsType.caption,
                        lineHeight = 16.sp,
                        color = NoticeDangerFg,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = !submitting) {
                if (submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = NoticeBlue,
                    )
                    Spacer(Modifier.width(CdsSpace.xs))
                }
                Text(
                    if (submitting) "提交中…" else "提交",
                    fontSize = CdsType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = if (submitting) NoticeFaint else NoticeBlue,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !submitting) {
                Text("取消", fontSize = CdsType.body, color = NoticeMeta)
            }
        },
    )
}

/**
 * 按文件头魔数判断图片真实类型。
 *
 * 上传时如果 MIME 与实际字节不符，学习通服务端按声明类型解码会失败或截断，
 * 所以这里直接从字节判断，不信任文件名和后缀。
 *
 * @return Pair(MIME, 扩展名)
 */
private fun sniff(b: ByteArray): Pair<String, String> {
    fun at(i: Int): Int = if (i < b.size) b[i].toInt() and 0xFF else -1
    return when {
        // JPEG: FF D8 FF
        at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> "image/jpeg" to "jpg"
        // PNG: 89 50 4E 47
        at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 -> "image/png" to "png"
        // GIF: 47 49 46 38
        at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x38 -> "image/gif" to "gif"
        // WEBP: RIFF....WEBP
        at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 &&
            at(8) == 0x57 && at(9) == 0x45 && at(10) == 0x42 && at(11) == 0x50 -> "image/webp" to "webp"
        // HEIC/HEIF: ....ftyp
        at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70 -> "image/heic" to "heic"
        else -> "image/jpeg" to "jpg"
    }
}
