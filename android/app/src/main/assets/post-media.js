(() => {
    const xhs = location.hostname === 'www.xiaohongshu.com';
    const match = location.pathname.match(xhs
        ? /^\/(?:explore|discovery\/item)\/([a-f\d]{24})\/?$/i
        : /^\/(?:video|note)\/(\d+)\/?$/);
    if (!match) return null;

    const id = match[1];
    const images = [];
    const videos = [];
    const liveVideos = [];
    let awaitingLive = false;
    let xhsNote = null;
    const secureUrls = values => [...new Set(values.filter(value => typeof value === 'string')
        .map(value => value.startsWith('//') ? 'https:' + value : value.replace(/^http:/, 'https:'))
        .filter(value => value.startsWith('https://')))];
    const addImage = variants => {
        const urls = secureUrls(variants);
        if (urls.length) images.push(urls);
    };
    const addVideo = variants => videos.push(...secureUrls(variants));

    const streamUrls = stream => {
        const urls = [];
        const push = s => { if (s) urls.push(...secureUrls([s.masterUrl, s.src, s.url, ...(s.backupUrls || [])])); };
        if (stream) for (const key of ['h264', 'h265', 'av1']) {
            const codec = stream[key];
            if (Array.isArray(codec)) codec.forEach(push);
            else if (codec && typeof codec === 'object') push(codec);
        }
        return urls;
    };
    // 实况图的视频流字段名各版本不一，深度遍历整张图片对象，凡是视频流地址都收进来。
    const deepVideoUrls = root => {
        const found = [];
        const seen = new WeakSet();
        const walk = value => {
            if (!value || typeof value !== 'object' || seen.has(value)) return;
            seen.add(value);
            if (value.h264 || value.h265 || value.av1) found.push(...streamUrls(value));
            if (typeof value.masterUrl === 'string') found.push(...secureUrls([value.masterUrl, ...(value.backupUrls || [])]));
            for (const child of Object.values(value)) {
                if (typeof child === 'string') {
                    if (/sns-video/i.test(child) || /\.mp4(\?|$)/i.test(child)) found.push(...secureUrls([child]));
                } else if (child && typeof child === 'object') walk(child);
            }
        };
        walk(root);
        return [...new Set(found)];
    };
    if (xhs) {
        const entry = window.__INITIAL_STATE__?.note?.noteDetailMap?.[id];
        const note = entry?.note;
        xhsNote = note;
        addVideo(streamUrls(note?.video?.media?.stream));
        if (!videos.length) addVideo(deepVideoUrls(note?.video));
        if (note?.type !== 'video' && note?.video == null) {
            for (const image of note?.imageList || []) {
                addImage([image.urlDefault, ...(image.infoList || []).map(info => info.url), image.url, image.urlPre]);
                // 实况图（Live）：静态封面之外还有一段视频流，单独收进 liveVideos 才能提取到动图。
                const clip = deepVideoUrls(image);
                if (clip.length) liveVideos.push(clip);
                else if (image?.livePhoto || image?.live_photo_type || image?.livePhotoType || image?.stream) awaitingLive = true;
            }
        }
        if (!images.length && !videos.length && !liveVideos.length) {
            const video = document.querySelector('#noteContainer video');
            addVideo([video?.currentSrc, video?.src]);
        }
    } else {
        const player = document.querySelector('[data-e2e="note-detail"] [data-e2e="player-container"]');
        const roots = [window.__xiuyiWorkMedia, window._ROUTER_DATA, window.__INITIAL_STATE__];
        if (player) {
            // The desktop carousel can mount only the active slide. The player receives the full work.
            const fiberKey = Object.keys(player).find(key => key.startsWith('__reactFiber$'));
            for (let fiber = player[fiberKey], depth = 0; fiber && depth < 20; fiber = fiber.return, depth++) {
                const info = fiber.memoizedProps?.awemeInfo;
                if (String(info?.awemeId ?? info?.aweme_id) === id) roots.push(info);
            }
        }
        const rendered = document.getElementById('RENDER_DATA')?.textContent;
        if (rendered) {
            try { roots.push(JSON.parse(decodeURIComponent(rendered))); } catch (_) { }
        }
        let item;
        let bestGallery = [];
        const addresses = value => {
            if (typeof value === 'string') return [value];
            if (Array.isArray(value)) return value.flatMap(addresses);
            return value?.urlList || value?.url_list || [value?.src, value?.url];
        };
        const videoAddresses = video => secureUrls([
            ...addresses(video?.playAddrH264 || video?.play_addr_h264),
            ...addresses(video?.playAddr || video?.play_addr),
            ...addresses(video?.downloadAddr || video?.download_addr)
        ]);
        const seen = new WeakSet();
        for (let i = 0; i < roots.length && i < 15000; i++) {
            const value = roots[i];
            if (!value || typeof value !== 'object' || seen.has(value)) continue;
            seen.add(value);
            if (String(value.awemeId ?? value.aweme_id) === id) {
                if (value.video && !item) item = value;
                const gallery = value.images?.length ? value.images : value.imagePostInfo?.images || value.image_post_info?.images;
                const slides = Array.isArray(gallery) ? gallery.map(image => ({
                    covers: secureUrls([...addresses(image), ...addresses(image?.displayImage || image?.display_image)]),
                    clips: videoAddresses(image?.video),
                    live: Number(image?.live_photo_type ?? image?.livePhotoType) === 1
                        || Number(image?.clip_type ?? image?.clipType) === 5 || Boolean(image?.video)
                })) : [];
                if (slides.length > bestGallery.length) bestGallery = slides;
                else if (slides.length && slides.length === bestGallery.length) {
                    for (let index = 0; index < slides.length; index++) {
                        const current = bestGallery[index];
                        const slide = slides[index];
                        current.covers = secureUrls([...current.covers, ...slide.covers]);
                        current.clips = secureUrls([...current.clips, ...slide.clips]);
                        current.live ||= slide.live;
                    }
                }
            }
            for (const child of Object.values(value)) {
                if (child && typeof child === 'object') roots.push(child);
            }
        }
        for (const slide of bestGallery) {
            if (slide.covers.length) images.push(slide.covers);
            if (slide.clips.length) liveVideos.push(slide.clips);
            else if (slide.live) awaitingLive = true;
        }
        if (!images.length && !liveVideos.length) addVideo(videoAddresses(item?.video));
        if (!images.length && !videos.length && !liveVideos.length && location.pathname.startsWith('/note/')) {
            for (const image of player?.querySelectorAll('.swiper-slide img') || []) {
                addImage([image.currentSrc, image.src]);
            }
        }
        if (!images.length && !videos.length && !liveVideos.length && location.pathname.startsWith('/video/')) {
            const video = document.querySelector('[data-e2e="feed-active-video"] video, [data-e2e="player-container"] video');
            addVideo([video?.currentSrc, video?.src]);
        }
    }

    // An explicit video metadata URL belongs to the document, unlike arbitrary videos in the feed.
    if (!images.length && !videos.length && !liveVideos.length) {
        addVideo(['og:video:secure_url', 'og:video:url', 'og:video'].map(property =>
            document.querySelector('meta[property="' + property + '"]')?.content));
    }
    let xhsDebug = '';
    if (xhs && xhsNote) {
        try { xhsDebug = JSON.stringify({ type: xhsNote.type, imageList: xhsNote.imageList || [] }); } catch (_) { }
    }
    return { id, title: (document.title || '').replace(/\s*-\s*(?:抖音|小红书)\s*$/, ''),
        images, videos: secureUrls(videos), liveVideos, awaitingLive, xhsDebug };
})();