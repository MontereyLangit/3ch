var _____WB$wombat$assign$function_____=function(name){return (globalThis._wb_wombat && globalThis._wb_wombat.local_init && globalThis._wb_wombat.local_init(name))||globalThis[name];};if(!globalThis.__WB_pmw){globalThis.__WB_pmw=function(obj){this.__WB_source=obj;return this;}}{
let window = _____WB$wombat$assign$function_____("window");
let self = _____WB$wombat$assign$function_____("self");
let document = _____WB$wombat$assign$function_____("document");
let location = _____WB$wombat$assign$function_____("location");
let top = _____WB$wombat$assign$function_____("top");
let parent = _____WB$wombat$assign$function_____("parent");
let frames = _____WB$wombat$assign$function_____("frames");
let opener = _____WB$wombat$assign$function_____("opener");
	let threadjs = "thread.js 2023/03/20";
	let spcheck = '';
	if (isSmartPhone() == true) spcheck = 'checked';
	let LINENUM,reloadbutton,getprev,preved;
	if (localStorage.getItem('treeView') === null) localStorage.setItem('treeView', true);
	if (localStorage.getItem('autoPost') === null) localStorage.setItem('autoPost', true);
	if (localStorage.getItem('backlinkOpen') === null) localStorage.setItem('backlinkOpen', false);
	if (localStorage.getItem('reCAPTCHA') === null) localStorage.setItem('reCAPTCHA', true);
	if (localStorage.getItem('tshide') === null) localStorage.setItem('tshide', true);
	if (localStorage.getItem('areload') === null) localStorage.setItem('areload', true);
	if (localStorage.getItem('ankfixed') === null) localStorage.setItem('ankfixed', true);
	if (localStorage.getItem('darkmode') === null) localStorage.setItem('darkmode', false);
	if (localStorage.getItem('autoscroll') === null) localStorage.setItem('autoscroll', false);
	if (localStorage.getItem('text2') === null) localStorage.setItem('text2', '');
	sessionStorage.removeItem('text');
	treeView = localStorage.getItem('treeView');
	reCAPTCHA = localStorage.getItem('reCAPTCHA');
	tshide = localStorage.getItem('tshide');
	ghide = localStorage.getItem('ghide');
	areload = localStorage.getItem('areload');
	ankfixed = localStorage.getItem('ankfixed');
	darkmode = localStorage.getItem('darkmode');
	autoscroll = localStorage.getItem('autoscroll');
	let mutejson;
	let mutelist = [];
	mutejson = localStorage.getItem('mutelist');
	if (mutejson) {
	mutelist = JSON.parse(mutejson);
	mutelist = mutelist.filter(Boolean);
	}
	let ngjson;
	let nglist = [];
	ngjson = localStorage.getItem('nglist');
	if (ngjson) {
	nglist = JSON.parse(ngjson);
	nglist = nglist.filter(Boolean);
	}
	let ntjson;
	let ntlist = [];
	ntjson = localStorage.getItem('ngtitle');
	if (ntjson) {
	ntlist = JSON.parse(ntjson);
	ntlist = ntlist.filter(Boolean);
	}
	let thread = '';
	let path = location.pathname.split('/');
	let bbs = path[3];
	let key = path[4];
	let ls = path[5];
	let res = [];
	let idlist = [];
	let imglist = [];
	let plist = [];
	if (ls && ls.indexOf('l') == -1 && ls.indexOf('n') == -1) areload = false;
if (isSmartPhone() == true) document.body.innerHTML += '<link href="https://web.archive.org/web/20230323122143/https://rentalbbs.net/css/sp.css" rel="stylesheet">';
if (darkmode == "true") document.body.innerHTML += '<link href="https://web.archive.org/web/20230323122143/https://rentalbbs.net/css/dark.css" rel="stylesheet">';
document.body.innerHTML += '<font color="tomato">■ 最新スレッドたれ流し中。。。('+bbs+')</font><div id="headline" class="hl_scroll" style="height: 200px;"></div><style id="prev-hide"></style>';
let style = document.createElement('style');
let stylesheet = '';
if (treeView != "true") stylesheet += '.treeView{display:none !important;}';
if (ghide == "all") stylesheet += '.image{display:none;}';
style.innerHTML = stylesheet;
document.body.appendChild(style);
document.body.innerHTML += '<link href="https://web.archive.org/web/20230323122143/https://rentalbbs.net/css/lightbox.css" rel="stylesheet"><style id="prev-hide"></style>';
document.getElementsByClassName('topmenu')[0].innerHTML += '<a class="menuitem" href="/'+bbs+'/subback.html">スレ一覧</a><a class="menuitem" href="javascript:void(0);" onclick="MenuClick(\'popular\')">人気レス一覧</a><a class="menuitem" href="javascript:void(0);" onclick="MenuClick(\'picture\')">画像一覧</a>';
if (isSmartPhone() == true) {
	document.getElementById("back").href = '/'+bbs+'/subback/';
	document.getElementById("bback").href = '/'+bbs+'/subback/';
}
ver = document.createElement("div");
ver.style.color = "dimgray";
ver.style.textAlign = "right";
ver.appendChild(document.createTextNode(threadjs));
document.body.appendChild(ver);
if (document.getElementsByTagName('form')[0]) document.getElementsByTagName('form')[0].id = 'postForm';
if (document.getElementsByTagName('textarea')[0]) {
	document.getElementsByTagName('textarea')[0].id = 'bbs-textarea';
	document.getElementsByTagName('textarea')[0].setAttribute('onchange', 'MSG()');
}
 if (localStorage.getItem('formfixed') == "true") {
     document.getElementById('postForm').style.backgroundColor = 'honeydew';
     document.getElementById('postForm').style.border = '1px outset honeydew';
     document.getElementById('postForm').style.position = 'fixed';
     document.getElementById('postForm').style.zIndex = '1';
	if (isSmartPhone() == true) {
     document.getElementById('postForm').style.bottom = '0';
     document.getElementById('postForm').style.left = '0';
	}else {
     document.getElementById('postForm').style.bottom = '5px';
     document.getElementById('postForm').style.left = '10px';
	}
     document.getElementById('postForm').innerHTML += '<label><input type="checkbox" id="isFixedForm" onchange="FixedForm();" checked>入力フォーム位置固定</label>';
 }else document.getElementById('postForm').innerHTML += '<label><input type="checkbox" id="isFixedForm" onchange="FixedForm();">入力フォーム位置固定</label>';

			let threaddata = document.getElementsByClassName('thread')[0];
			let data = threaddata.innerHTML.split('\n');
			data.forEach(function(value) {
			if (value.indexOf('class="post"') == -1) return;
			let number = value.match(/<div class="post" id="([0-9]+)" data-date="NG"/);
			if (!number) return;
			number = number[1];
			if (!document.getElementById(number)) return;
			if (!getprev && !document.getElementById(2) && number > 2) getprev = number;
			let numtext = '<a href="javascript:void(0);" onclick="Menu('+number+')" class="number" id="number-'+number+'">'+document.getElementById('number-'+number).innerHTML+'</a>';
			let nametext = '<div class="name" id="name-'+number+'" style="'+document.getElementById('name-'+number).style.cssText+'">'+document.getElementById('name-'+number).innerHTML+'</div>';
			let datetext = '<div class="date" id="date-'+number+'">'+document.getElementById('date-'+number).innerHTML+'</div>';
			let msgtext = '<div class="message" id="msg-'+number+'">'+document.getElementById('msg-'+number).innerHTML+'</div>';
			if (isSmartPhone() == true) document.getElementById(number).innerHTML = numtext+nametext+'<div class="menu" id="menu-'+number+'" style="display:none;"></div>'+msgtext+datetext+'<div id="replys-'+number+'" style="display:none;"><img class="aresicon" src="//web.archive.org/web/20230323122143/https://rentalbbs.net/static/ares.svg" width="12" height="12"><small id="rcount-'+number+'" style="margin-left:3px;color:#000;"></small> :<span id="back-'+number+'"></span></div>';
			else document.getElementById(number).innerHTML = numtext+nametext+datetext+'<div class="menu" id="menu-'+number+'" style="display:none;"></div>'+msgtext+'<div id="replys-'+number+'" style="display:none;"><img class="aresicon" src="//web.archive.org/web/20230323122143/https://rentalbbs.net/static/ares.svg" width="12" height="12"><small id="rcount-'+number+'" style="margin-left:3px;color:#000;"></small> :<span id="back-'+number+'"></span></div>';
			let NG;
			let ntext = document.getElementById('name-'+number).innerHTML;
			let NAME = ntext.match(/<b>(.*)<\/b>/);
			let from;
			if (NAME) from = NAME[1];
			from = from.replace('</a>', '');
			let names = from.split('</b>');
			let name = names[0];
			name = name.replace('<b>', '');
			if (isSmartPhone() == false) name = '<b>'+name+'</b>';
			let id2 = names[1];
			let id3 = names[2];
			let id4 = names[3];
			if (id2) {
			if (NG != 'NG') NG = MuteCheck(id2);
			id2 = nameid(id2,2,number);
			}
			if (id3) {
			if (NG != 'NG') NG = MuteCheck(id3);
			id3 = nameid(id3,3,number);
			}
			if (id4) {
			if (NG != 'NG') NG = MuteCheck(id4);
			id4 = nameid(id4,4,number);
			}
			let mailto = ntext.match(/<a href="mailto:(.+)"><b>/);
			let mail;
			if (ntext.indexOf('mailto:') != -1) mail = mailto[1];
			if (id2) name += ' '+id2;
			if (id3) name += ' '+id3;
			if (id4) name += ' '+id4;
			document.getElementById('name-'+number).innerHTML = name;
			if (mail) document.getElementById('name-'+number).insertAdjacentHTML('afterend', '<div class="mail">['+mail+']</div>');
			let dateid = document.getElementById('date-'+number).innerHTML;
			let dateids = dateid.split(' ');
			let date = dateids[0]+' '+dateids[1];
			let id = [];
			if (dateids[2]) {
			if (NG != 'NG') NG = MuteCheck(dateids[2]);
			id[0] = ID(dateids[2],0,number);
			}
			if (dateids[3]) {
			if (NG != 'NG') NG = MuteCheck(dateids[3]);
			id[1] = ID(dateids[3],1,number);
			}
			if (dateids[4]) {
			if (NG != 'NG') NG = MuteCheck(dateids[4]);
			id[2] = ID(dateids[4],2,number);
			}
			if (dateids[5]) {
			if (NG != 'NG') NG = MuteCheck(dateids[5]);
			id[3] = ID(dateids[5],3,number);
			}
			let ids = '<span class="ids">';
			if (id[0]) ids += ' '+id[0];
			if (id[1]) ids += ' '+id[1];
			if (id[2]) ids += ' '+id[2];
			if (id[3]) ids += ' '+id[3];
			ids += '</span>';
			if (isSmartPhone() == true) document.getElementById('date-'+number).innerHTML = ids+date;
			else document.getElementById('date-'+number).innerHTML = date+ids;
			let message = document.getElementById('msg-'+number).innerHTML;
			let rnum = message.match(/&gt;&gt;([0-9]+)(?![-\d])/);
			if (rnum) rnum = rnum[1];
			if (rnum != number && rnum != 1 && rnum < 1000 && document.getElementById(rnum) && tshide != "false" && treeView != "false") document.getElementById(number).style.display = 'none';
			if (document.getElementById('back-'+rnum)) {
			document.getElementById('back-'+rnum).innerHTML += '<a style="margin-left:5px;font-size:.7em;color:#34345c" href="javascript:void(0);">&gt;&gt;'+number+'</a>';
			let replycount = $('#back-'+rnum).children().length;
			if (replycount < 3) document.getElementById('number-'+rnum).style.color = '#518dc9';
			else if (replycount < 5) document.getElementById('number-'+rnum).style.color = '#a551c9';
			else if (replycount < 10) document.getElementById('number-'+rnum).style.color = 'darkred';
			else document.getElementById('number-'+rnum).style.color = 'darkgoldenrod';
			document.getElementById('rcount-'+rnum).innerHTML = replycount;
			document.getElementById('replys-'+rnum).style.display = "block";
			if (replycount == 3) plist.push(rnum);
			}
			let wiki = message.match(/.*(\[\[.+\]\]).*/);
			if (wiki) message = message.replace(wiki[1],          
                        function(){
			let a;
			   a = arguments[0].replace('[[','');
			   a = a.replace(']]','');
                            return '<a href="https://web.archive.org/web/20230323122143/https://ja.wikipedia.org/wiki/'+a+'" title="'+a+'" target="_blank">'+a+'</a>';
                        });
			if (message.indexOf('<span class="AA">') != -1) {
			message = message.replace('<span class="AA">','');
			message = message.replace('</span>','');
			document.getElementById('msg-'+number).className += " AA";
			}
			if (message.indexOf('data-lightbox="image"') != -1) imglist.push(number);
			document.getElementById('msg-'+number).innerHTML = message;
			if (NG != 'NG') NG = WordCheck(name+mail+message);
			if (NG == 'NG') Muten(number);
			LINENUM = number;
			});

function Post() {
 setTimeout(Getresponse, 1500);
 if (areload != "true") setTimeout(reload, 3000, LINENUM);
 let cookname = escape(document.getElementsByName("FROM")[0].value); 
 document.cookie = "NAME="+cookname+"; Max-Age=7776000; path=/";
 let cookmail = escape(document.getElementsByName("mail")[0].value);
 document.cookie = "MAIL="+cookmail+"; Max-Age=7776000; path=/";
}

function Getresponse() {
 	if (getCookie("response")) {
	document.getElementById('ntxt').innerHTML = decodeURI(getCookie("response"));
	notice();
	if (decodeURI(getCookie("response")) != "&#26360;&#12365;&#12371;&#12415;&#12414;&#12375;&#12383;" && sessionStorage.getItem('text')) document.getElementById('bbs-textarea').value = sessionStorage.getItem('text');
	else sessionStorage.removeItem('text');
	}else {
	document.getElementById('ntxt').innerHTML = '書き込みが完了しました';
	notice();
	if (sessionStorage.getItem('text')) document.getElementById('bbs-textarea').value = sessionStorage.getItem('text'); 
	}
}

function l(e){
 var N=getCookie("NAME"),M=getCookie("MAIL"),i;
 with(document) for(i=0;i<forms.length;i++)if(forms[i].FROM&&forms[i].mail)with(forms[i]){
  FROM.value=N;
  mail.value=M;
 }
}
onload=l;
function getCookie(key, tmp1, tmp2, xx1, xx2, xx3) {
 tmp1 = " " + document.cookie + ";";
 while(tmp1.match(/\+/)) {tmp1 = tmp1.replace("+", " ");};
 xx1 = xx2 = 0;
 len = tmp1.length;
 while (xx1 < len) {
  xx2 = tmp1.indexOf(";", xx1);
  tmp2 = tmp1.substring(xx1 + 1, xx2);
  xx3 = tmp2.indexOf("=");
  if (tmp2.substring(0, xx3) == key) {return(unescape(tmp2.substring(xx3 + 1, xx2 - xx1 - 1)));}
  xx1 = xx2 + 1;
 }
 return("");
}

$(function() {
 $('#headline').load('/test/headline.php?bbs='+bbs);
});
setInterval(headline, 5000);

if (areload == "true" && document.getElementById('postForm').style.display != "none") {
 setInterval(reload, 5000, 'auto');
}

if (getprev) {
			let prevbutton = document.createElement('center');
			prevbutton.id = "prevbutton";
			prevbutton.innerHTML = '<a name="1"></a><a href="#1" onclick="prev('+getprev+')">前のレスを取得</a>';
			document.getElementById(getprev).before(prevbutton);
}

let modal = document.createElement('div');
modal.innerHTML = '<div style="background-color:#fefefe;margin:auto;padding:20px;border:1px solid #888;width:500px;max-width:85%;"><span style="color:#000;float:right;font-size:28px;font-weight:bold;cursor:pointer;" class="rclose" onclick="rclose()">×</span><div id="modal_text" style="width: 100%;display:table;padding:5px;color:#3e475a;font-family: arial,helvetica,sans-serif;font-size:10pt;margin: 0 4px;padding-left:4px;padding-right:4px;">'+
'</div></div>';
modal.id = 'rModal';
modal.style.cssText = 'position: fixed; z-index: 1; padding-top: 100px; left: 0px; top: 0px; width: 100%; height: 100%; overflow: auto; background-color: rgba(0, 0, 0, 0.4);';
modal.style.display = 'none';
document.body.appendChild(modal);

let notific = document.createElement('div');
notific.innerHTML = '<div id="ntxt" class="option_noti_2">'+'</div>';
notific.className = 'option_noti_1';
notific.id = 'notific';
notific.style.cssText = 'display:none;opacity: 0;';
document.body.appendChild(notific);

var inactive = document.createElement("script");
inactive.src = "https://web.archive.org/web/20230323122143/https://rentalbbs.net/js/inactive.js";
document.body.appendChild(inactive);

var lightbox = document.createElement("script");
lightbox.src = "https://web.archive.org/web/20230323122143/https://rentalbbs.net/js/lightbox.js";
document.body.appendChild(lightbox);

$(document).on("mouseover", ".ank",function(e){
	var timer = setTimeout(function(_this){
		let anknum = $(_this).text().replace('>>', '');
		let repnum = $(_this).attr('class').replace('ank rep-', '');
		if (anknum != "1" && getprev > anknum) prev(getprev,true);
		//ResAnchor(anknum,repnum);
	},0,$(this));
});
$(document).on("mouseover", ".ank2",function(e){
let repnum,anks;
	var t = setTimeout(function(_this){
		let anknum = $(_this).text().replace('>>', '');
		repnum = $(_this).attr('class').replace('ank2 rep-', '');
		anks = anknum.split('-');
		if (getprev > anks[0] || getprev > anks[1]) prev(getprev,true);
		ResAnchor2(anks[0],anks[1],repnum);
	},500,$(this));
});

$(document).on("mouseover", ".id",function(e){
	var timer = setTimeout(function(_this){
		let i = $(_this).text().split('(');
		let c,f;
		if (i[1]) c = i[1].replace(')', '');
		else c = 1;
		let n;
		if ($(_this).parent().attr('id')) n = $(_this).parent().attr('id').replace('date-', '');
		if (!$(_this).attr('id')) {
		$(_this).attr('id', 'id-'+i[0]+'-'+n);
		f = 'id-'+i[0]+'-'+n;
		}
		else f = false;
		HighLightId(i[0],c,f);
	},500,$(this));
});

document.body.onclick = function (event) {
	let x = event.clientX;
	let y = event.clientY;
	let e = document.elementsFromPoint(x, y);
	let repid,menid,insid,rt,ri;
	e.forEach(function(el) {
		if (el.className == "rep-comment") {
		repid = el.id;
		}
		else if (el.className == "menu") {
		menid = el.id;
		}
		else if (el.tagName == "INS") {
		insid = el.id;
		}
		if (el.className == "number") rt = true;
		if (el.className == "id" || el.className == "ank2" || el.className == "id id2") ri = true;
	});
	let reps = document.querySelectorAll(".rep-comment");
	if (!reps) return;
	reps.forEach(function(v) {
	 var timer = setTimeout(function(){
	  if (v.id == repid) return;
	   v.style.display = 'none';
	 },100);
	});
	let mens = document.querySelectorAll(".menu");
	if (!mens) return;
	mens.forEach(function(v) {
	 var timer = setTimeout(function(){
	  if (v.id == menid || rt) return;
	   v.style.display = 'none';
	 },100);
	});
	let inss = document.querySelectorAll("ins");
	if (!inss) return;
	inss.forEach(function(v) {
	 var timer = setTimeout(function(){
	  if (v.id == insid || ri) return;
	   v.style.display = 'none';
	 },100);
	});
}

!function(a){"function"==typeof define&&define.amd?define(["jquery"],a):"object"==typeof exports?module.exports=a(require("jquery")):a(jQuery)}(function(a){function i(){var b,c,d={height:f.innerHeight,width:f.innerWidth};return d.height||(b=e.compatMode,(b||!a.support.boxModel)&&(c="CSS1Compat"===b?g:e.body,d={height:c.clientHeight,width:c.clientWidth})),d}function j(){return{top:f.pageYOffset||g.scrollTop||e.body.scrollTop,left:f.pageXOffset||g.scrollLeft||e.body.scrollLeft}}function k(){if(b.length){var e=0,f=a.map(b,function(a){var b=a.data.selector,c=a.$element;return b?c.find(b):c});for(c=c||i(),d=d||j();e<b.length;e++)if(a.contains(g,f[e][0])){var h=a(f[e]),k={height:h[0].offsetHeight,width:h[0].offsetWidth},l=h.offset(),m=h.data("inview");if(!d||!c)return;l.top+k.height>d.top&&l.top<d.top+c.height&&l.left+k.width>d.left&&l.left<d.left+c.width?m||h.data("inview",!0).trigger("inview",[!0]):m&&h.data("inview",!1).trigger("inview",[!1])}}}var c,d,h,b=[],e=document,f=window,g=e.documentElement;a.event.special.inview={add:function(c){b.push({data:c,$element:a(this),element:this}),!h&&b.length&&(h=setInterval(k,250))},remove:function(a){for(var c=0;c<b.length;c++){var d=b[c];if(d.element===this&&d.data.guid===a.guid){b.splice(c,1);break}}b.length||(clearInterval(h),h=null)}},a(f).on("scroll resize scrollstop",function(){c=d=null}),!g.addEventListener&&g.attachEvent&&g.attachEvent("onfocusin",function(){d=null})});

$(document).ready(function(){
	$('#linkToTop').on('click',function(e){
		e.preventDefault();
		$('html,body').scrollTop(0);
	});	

	$(document).on("click",".up",function(e){
		$(this).fadeOut("slow");
		$("html,body").animate({scrollTop:$("h1").scrollTop()},{duration:500});
		e.preventDefault();
	});

	$(document).on("click",".down",function(e){
		$(this).fadeOut("slow");
		$("html,body").animate({scrollTop:$(".footer").position().top},{duration:500});
		e.preventDefault();
	});



	$(document).on("inview",".footer",function(e,inview){
	
	
		if(inview){
			if($(".down").is(":visible")){
				$(".down").fadeOut("fast");
				$(".up").fadeIn("fast");
			}
		} else {
			if(!$(".down").is(":visible")){
				$(".down").fadeIn("fast");
			}
		}
	})



	$(document).on("inview","h1",function(e,inview){
		if(inview){
			if($(".up").is(":visible")){
				$(".up").fadeOut("fast");
				$(".down").fadeIn("fast");
			}
		} else {
			if(!$(".up").is(":visible")){
				$(".up").fadeIn("fast");
			}
		}
	})

	if($(window).scrollTop() > $("h1").scrollTop()){
		$(".up").fadeIn("sfast");
	}


	$("body").append(
		'<div class="up_down_div" style="z-index:10000;position: fixed; bottom: 220px; right: 10px; top: 333px;">'+
		'<div style="position:relative">'+
		'<div style="font-size:16px;position:absolute;top:-30px;right:0px">'+
		'<a href="#" class="up" style="color: rgba(0, 0, 0, 0.3); display: none;"><div class="fas fa-chevron-circle-up">▲</div></a>'+
		'</div>'+
		'<div style="font-size:16px;position:absolute;top:+30px;right:0px">'+
		'<a href="#" class="down" style="color: rgba(0, 0, 0, 0.3); "><div class="fas fa-chevron-circle-down">▼</div></a>'+
		'</div>'+
		'</div>'+
		'</div>'
	);



});

function headline() {
    $.ajax({
        type: "GET",
 
        url: "/test/headline.php?bbs="+bbs,
 
        cache: true,

        success: function (data) {
        	document.getElementById('headline').innerHTML = data;
        },

        error: function () {
		return;
        }
    });
 
}

function Num(n) {
if (!document.getElementById('postForm') || document.getElementById('postForm').style.display == "none") return;
 if (ankfixed == "true") {
     document.getElementById("isFixedForm").checked = true; 
     document.getElementById('postForm').style.backgroundColor = 'honeydew';
     document.getElementById('postForm').style.border = '1px outset honeydew';
     document.getElementById('postForm').style.position = 'fixed';
     document.getElementById('postForm').style.zIndex = '1';
	if (isSmartPhone() == true) {
     document.getElementById('postForm').style.bottom = '0';
     document.getElementById('postForm').style.left = '0';
	}else {
     document.getElementById('postForm').style.bottom = '5px';
     document.getElementById('postForm').style.left = '10px';
	}
 }
if (n) document.getElementById('bbs-textarea').value += '>>'+n+'\n';
}

function Menu(n) {
if (!document.getElementById('menu-'+n)) return;
if (!document.getElementById('menu-'+n).innerHTML) document.getElementById('menu-'+n).innerHTML = '<a style="color:#000;float:right;font-size:18px;font-weight:bold;cursor:pointer;" href="javascript:void(0);" onclick="Mclose('+n+')" class="mclose">×</a><div style="width: 100%;display:table;padding:5px;color:#3e475a;font-family: arial,helvetica,sans-serif;font-size:10px;margin: 0 4px;padding-left:4px;padding-right:4px;"><a class="menulink" href="javascript:void(0);" onclick="Num(\'\')">書き込み欄を開く</a><br><a class="menulink" href="javascript:void(0);" onclick="Num(\''+n+'\')">&gt;&gt;'+n+' へ返信</a><br><a class="menulink" href="javascript:void(0);" onclick="BackMSG()">下書きを復元</a><br><div style="font-weight:bold;">ミュート</div><a class="menulink" href="javascript:void(0);" onclick="mute(\'list\')">ミュートリスト</a>&emsp;<a class="menulink" href="javascript:void(0);" onclick="mute(\'reset\')">ミュートをリセット</a><br><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'ngword\')">NGワード</a>&emsp;<a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'ngtitle\')">スレタイNG</a><div style="font-weight:bold;">レス情報コピー</div><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'Copyr-'+n+'\')">レス</a>&emsp;<a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'Copyur-'+n+'\')">URL+レス</a><br><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'Copytur-'+n+'\')">タイトル+URL+レス</a><br><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'Copyu-'+n+'\')">URL</a><br><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'Copy4-'+n+'\')">書式４</a><div style="font-weight:bold;">スレッド</div><a class="menulink" href="/search/?q='+encodeURI(document.title.replace(/(★+.*|part+.*|Part+.*|\d+.*)/, ''))+'" target="search">関連スレ検索</a><br><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'CreateThread\')">次スレッド作成</a><br><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'CopyThreadLink\')">タイトルとスレッドURLをコピー</a><br><div style="font-weight:bold;">その他</div><a class="menulink" href="javascript:void(0);" onclick="MenuClick(\'setting\')">閲覧設定</a></div>';
if (document.getElementById('menu-'+n).style.display == 'none') document.getElementById('menu-'+n).style.display = 'block';
else document.getElementById('menu-'+n).style.display = 'none';
}

function Mclose(n) {
if (!document.getElementById('menu-'+n)) return;
document.getElementById('menu-'+n).style.display = 'none';
}

function ResAnchor(n,r) {
if (!document.getElementById('msg-'+r)) return;
if (!document.getElementById(n)) prev(getprev);
if (!document.getElementById('reply-'+r+'-'+n)) document.getElementById('msg-'+r).innerHTML = '<dl class="rep-comment" id="reply-'+r+'-'+n+'">'+document.getElementById(n).innerHTML+'</dl>'+document.getElementById('msg-'+r).innerHTML;
else document.getElementById('reply-'+r+'-'+n).style.display = 'block';
}

function ResAnchor2(a,b,r) {
if (!document.getElementById('msg-'+r)) return;
if (!document.getElementById(a) || !document.getElementById(b)) return;
if (!document.getElementById('reply-'+a+'-'+b+'-'+r)) {
document.getElementById('msg-'+r).innerHTML = '<dl class="rep-comment" id="reply-'+a+'-'+b+'-'+r+'"></dl>'+document.getElementById('msg-'+r).innerHTML;
let d = b;
++d;
 for (let c = a; c < d; c++) {
  if (document.getElementById(c) === null) break;
  if (document.getElementById(c)) document.getElementById('reply-'+a+'-'+b+'-'+r).innerHTML += document.getElementById(c).innerHTML;
 }
}
else document.getElementById('reply-'+a+'-'+b+'-'+r).style.display = 'block';
}

function HighLightId(ID,count,e) {
if (!document.getElementById(e) || !e) return;
			let slip = '';
			if (ID.indexOf('ID:') != -1) {
			slip = ID.substring(11);
			ID = ID.substring(0,11);
			}
			let idr = idlist[ID];
			let idcount;
			if (idr) idcount = idr.length;
			if (idcount > 1) document.getElementById(e).innerHTML = ID+slip+'('+count+'/'+idcount+')';
			else document.getElementById(e).innerHTML = ID+slip;
}

function IdClick(ID,n) {
if (!document.getElementById('date-'+n)) return;
if (document.getElementById(ID+'-ins-'+n)) {
if (document.getElementById(ID+'-ins-'+n).style.display == 'none') document.getElementById(ID+'-ins-'+n).style.display = 'block';
else document.getElementById(ID+'-ins-'+n).style.display = 'none';
return;
}
			let idr = idlist[ID];
			let idcount = idr.length;
			let ins = '<ins id="'+ID+'-ins-'+n+'" style="background-color: lavender; border: 1px outset lavender; color: black; opacity: 0.95; position: absolute; text-decoration: none; left: 3em; margin-top: 1em; z-index: 10;"><dl style="margin: 0.5em 0.5em 0px;">';
			ins += '<div><div><span style="font-weight:bold;">'+ID+'</span> '+idcount+'回 <a style="color:#000;float:right;font-size:18px;font-weight:bold;cursor:pointer;" href="javascript:void(0);" onclick="Iclose(\''+ID+'-ins-'+n+'\')" class="mclose">×</a></div><a href="javascript:void(0);" onclick="mute(\''+ID+'\')" style="color:black;">ミュートする</a></div>'
			idr.forEach(function(value) {
			ins += document.getElementById(value).innerHTML;
			});
			ins += '</dl></ins>';
			document.getElementById('date-'+n).innerHTML += ins;
}

function Iclose(a) {document.getElementById(a).style.display = 'none';}

function isSmartPhone() {
let v = false;
  if (navigator.userAgent.match(/iPhone|Android.+Mobile/)) {
    v = true;
  } else {
    v = false;
  }
 if (localStorage.getItem('viewer') == 'sp') v = true;
 else if (localStorage.getItem('viewer') == 'pc') v = false;
 if (location.search.indexOf('v=sp') != -1) v = true;
	return v;
}

function reload(st) {
	if (st == 'auto') st = LINENUM;
	if (time() - localStorage.getItem('rtime') < 5) return;
	let rscont = LINENUM;
	let newcount = 0;
	let request = new XMLHttpRequest();
	request.open('GET', '/test/read.cgi/' + bbs + '/' + key + '/' + st + '-n');
	request.timeout = 3 * 1000;
	request.send();
	request.onreadystatechange = () => {
		if(request.readyState === 4 && request.status === 200) {
			if (!document.getElementById('a-'+rscont)) {
			let a1 = document.createElement("a");
			a1.id = 'a-'+rscont;
			let mae = rscont;
			mae--;
			if (document.getElementById(mae)) document.getElementById(mae).after(a1);
			if (document.getElementById('a-'+rscont)) document.getElementById('a-'+rscont).setAttribute('name',rscont);
			}
			let data = request.responseText.split('\n');
			data.forEach(function(value) {
			if (value.indexOf('class="post"') == -1) return;
			let number = value.match(/<div class="post" id="([0-9]+)" data-date="NG"/);
			if (!number) return;
			number = number[1];
			if (rscont == number) return;
			let numtext = '<a href="javascript:void(0);" onclick="Menu('+number+')" class="number" id="number-'+number+'">'+number+' : '+'</a>';
			let NG;
			let from,names;
			from = value.match(/<b>(.*)<\/b>/);
			if (from) names = from[1].split('</b>');
			let name = names[0];
			if (!name) return;
			name = name.replace('<b>', '');
			if (isSmartPhone() == false) name = '<b>'+name+'</b>';
			let id2 = names[1];
			let id3 = names[2];
			let id4 = names[3];
			if (id2) {
			if (NG != 'NG') NG = MuteCheck(id2);
			id2 = nameid(id2,2,number);
			}
			if (id3) {
			if (NG != 'NG') NG = MuteCheck(id3);
			id3 = nameid(id3,3,number);
			}
			if (id4) {
			if (NG != 'NG') NG = MuteCheck(id4);
			id4 = nameid(id4,4,number);
			}
			let mailto = value.match(/<a href="mailto:(.+)"><b>/);
			let mail;
			if (value.indexOf('mailto:') != -1) mail = mailto[1];
			if (id2) name += ' '+id2;
			if (id3) name += ' '+id3;
			if (id4) name += ' '+id4;
			let namecs = value.match(/<div class="name" id="name-[0-9]+" style="(.+)"><b>/);
			let namecss = '';
			if (namecs) namecss = namecs[1];
			if (namecss.indexOf('mailto:') != -1) namecss = namecss.match(/(.+)"><a href="mailto:/)[1];
			let nametext = '<div class="name" id="name-'+number+'" style="'+namecss+'">'+name+'</div>';
			if (mail) nametext += '<div class="mail">['+mail+']</div>';
			let dateid = value.match(/id="date-[0-9]+">(.+)<\/div><div class="message"/);
			let dateids;
			if (dateid) dateids = dateid[1].split(' ');
			if (!dateids) return;
			let date = dateids[0]+' '+dateids[1];
			let id = [];
			if (dateids[2]) {
			if (NG != 'NG') NG = MuteCheck(dateids[2]);
			id[0] = ID(dateids[2],0,number);
			}
			if (dateids[3]) {
			if (NG != 'NG') NG = MuteCheck(dateids[3]);
			id[1] = ID(dateids[3],1,number);
			}
			if (dateids[4]) {
			if (NG != 'NG') NG = MuteCheck(dateids[4]);
			id[2] = ID(dateids[4],2,number);
			}
			if (dateids[5]) {
			if (NG != 'NG') NG = MuteCheck(dateids[5]);
			id[3] = ID(dateids[5],3,number);
			}
			let ids = '<span class="ids">';
			if (id[0]) ids += ' '+id[0];
			if (id[1]) ids += ' '+id[1];
			if (id[2]) ids += ' '+id[2];
			if (id[3]) ids += ' '+id[3];
			ids += '</span>';
			let datetext;
			if (isSmartPhone() == true) datetext = '<div class="date" id="date-'+number+'">'+ids+date+'</div>';
			else datetext = '<div class="date" id="date-'+number+'">'+date+ids+'</div>';
			let mes = value.match(/<div class="message" id="msg-[0-9]+"> (.+) <\/div>/);
			let message;
			if (mes) message = mes[1];
			if (!message) return;
			let rnum = message.match(/&gt;&gt;([0-9]+)(?![-\d])/);
			if (rnum) rnum = rnum[1];
			if (document.getElementById('back-'+rnum)) {
			document.getElementById('back-'+rnum).innerHTML += '<a style="margin-left:5px;font-size:.7em;color:#34345c" href="javascript:void(0);">&gt;&gt;'+number+'</a>';
			let replycount = $('#back-'+rnum).children().length;
			if (replycount < 3) document.getElementById('number-'+rnum).style.color = '#518dc9';
			else if (replycount < 5) document.getElementById('number-'+rnum).style.color = '#a551c9';
			else if (replycount < 10) document.getElementById('number-'+rnum).style.color = 'darkred';
			else document.getElementById('number-'+rnum).style.color = 'darkgoldenrod';
			document.getElementById('rcount-'+rnum).innerHTML = replycount;
			document.getElementById('replys-'+rnum).style.display = "block";
			if (replycount == 3) plist.push(rnum);
			}
			let wiki = message.match(/.*(\[\[.+\]\]).*/);
			if (wiki) message = message.replace(wiki[1],          
                        function(){
			let a;
			   a = arguments[0].replace('[[','');
			   a = a.replace(']]','');
                            return '<a href="https://web.archive.org/web/20230323122143/https://ja.wikipedia.org/wiki/'+a+'" title="'+a+'" target="_blank">'+a+'</a>';
                        });
			let msgtext = '<div class="message" id="msg-'+number+'">'+message+'</div>';
			let newpost = document.createElement("div");
			newpost.className = 'post';
			newpost.id = number;
			newpost.dataset.date = 'NG';
			newpost.dataset.userid = dateids[2];
			newpost.dataset.id = number;
			if (isSmartPhone() == true) newpost.innerHTML = numtext+nametext+'<div class="menu" id="menu-'+number+'" style="display:none;"></div>'+msgtext+datetext+'<div id="replys-'+number+'" style="display:none;"><img class="aresicon" src="//web.archive.org/web/20230323122143/https://rentalbbs.net/static/ares.svg" width="12" height="12"><small id="rcount-'+number+'" style="margin-left:3px;color:#000;"></small> :<span id="back-'+number+'"></span></div>';
			else newpost.innerHTML = numtext+nametext+datetext+'<div class="menu" id="menu-'+number+'" style="display:none;"></div>'+msgtext+'<div id="replys-'+number+'" style="display:none;"><img class="aresicon" src="//web.archive.org/web/20230323122143/https://rentalbbs.net/static/ares.svg" width="12" height="12"><small id="rcount-'+number+'" style="margin-left:3px;color:#000;"></small> :<span id="back-'+number+'"></span></div>';
			let mae = number;
			mae--;
			if (document.getElementById(mae)) document.getElementById(mae).after(newpost);
			else threaddata.appendChild(newpost);
			if (message.indexOf('<span class="AA">') != -1) {
			message = message.replace('<span class="AA">','');
			message = message.replace('</span>','');
			document.getElementById('msg-'+number).className += " AA";
			}
			if (message.indexOf('data-lightbox="image"') != -1) imglist.push(number);
			document.getElementById('msg-'+number).innerHTML = message;
			if (NG != 'NG') NG = WordCheck(name+mail+message);
			if (NG == 'NG') Muten(number);
			LINENUM = number;
			newcount++;
			});
			if (newcount > 0) {
			 document.getElementById('ntxt').innerHTML = '+'+newcount+'件 の新着レス <a id="s_view" class="asetting_1" onclick="s_view('+rscont+');" href="#'+rscont+'">▼</a>';
			 notice();
			 if (autoscroll == "true") $("html,body").animate({scrollTop:$('#'+rscont).position().top},{duration:500});
			}
			if (document.getElementById('reloadbutton')) {
			 document.getElementById('reloadbutton').setAttribute('onclick', 'reload('+LINENUM+')');
			 reloadbutton.href = '#'+LINENUM;
			}
			if (areload != "true") localStorage.setItem('rtime', time());
		}
	};
}

function prev(to,h) {
			if (!h) {
			 document.getElementById('prevbutton').style.display = 'none';
			 document.getElementById('prev-hide').innerHTML = '';
			}else {
			 document.getElementById('prev-hide').innerHTML = '.prev{display:none !important;}';
			}
if (preved) {
	if (!h) {
	document.getElementById('ntxt').innerHTML = '前レスを取得しました';
	notice();
	}
return;
}
	preved = true;
	to--;
	let request = new XMLHttpRequest();
	request.open('GET', '/test/read.cgi/' + bbs + '/' + key + '/2-'+to+'n');
	request.timeout = 3 * 1000;
	request.send();
	request.onreadystatechange = () => {
		if(request.readyState === 4 && request.status === 200) {
			let data = request.responseText.split('\n');
			data.forEach(function(value) {
			if (value.indexOf('class="post"') == -1) return;
			let number = value.match(/<div class="post" id="([0-9]+)" data-date="NG"/);
			if (!number) return;
			number = number[1];
			if (to < number) return;
			let numtext = '<a href="javascript:void(0);" onclick="Menu('+number+')" class="number" id="number-'+number+'">'+number+' : '+'</a>';
			let NG;
			let from,names;
			from = value.match(/<b>(.*)<\/b>/);
			if (from) names = from[1].split('</b>');
			let name = names[0];
			if (!name) return;
			name = name.replace('<b>', '');
			if (isSmartPhone() == false) name = '<b>'+name+'</b>';
			let id2 = names[1];
			let id3 = names[2];
			let id4 = names[3];
			if (id2) {
			if (NG != 'NG') NG = MuteCheck(id2);
			id2 = nameid(id2,2,number);
			}
			if (id3) {
			if (NG != 'NG') NG = MuteCheck(id3);
			id3 = nameid(id3,3,number);
			}
			if (id4) {
			if (NG != 'NG') NG = MuteCheck(id4);
			id4 = nameid(id4,4,number);
			}
			let mailto = value.match(/<a href="mailto:(.+)"><b>/);
			let mail;
			if (value.indexOf('mailto:') != -1) mail = mailto[1];
			if (id2) name += ' '+id2;
			if (id3) name += ' '+id3;
			if (id4) name += ' '+id4;
			let namecs = value.match(/<div class="name" id="name-[0-9]+" style="(.+)"><b>/);
			let namecss = '';
			if (namecs) namecss = namecs[1];
			if (namecss.indexOf('mailto:') != -1) namecss = namecss.match(/(.+)"><a href="mailto:/)[1];
			let nametext = '<div class="name" id="name-'+number+'" style="'+namecss+'">'+name+'</div>';
			if (mail) nametext += '<div class="mail">['+mail+']</div>';
			let dateid = value.match(/id="date-[0-9]+">(.+)<\/div><div class="message"/);
			let dateids;
			if (dateid) dateids = dateid[1].split(' ');
			if (!dateids) return;
			let date = dateids[0]+' '+dateids[1];
			let id = [];
			if (dateids[2]) {
			if (NG != 'NG') NG = MuteCheck(dateids[2]);
			id[0] = ID(dateids[2],0,number);
			}
			if (dateids[3]) {
			if (NG != 'NG') NG = MuteCheck(dateids[3]);
			id[1] = ID(dateids[3],1,number);
			}
			if (dateids[4]) {
			if (NG != 'NG') NG = MuteCheck(dateids[4]);
			id[2] = ID(dateids[4],2,number);
			}
			if (dateids[5]) {
			if (NG != 'NG') NG = MuteCheck(dateids[5]);
			id[3] = ID(dateids[5],3,number);
			}
			let ids = '<span class="ids">';
			if (id[0]) ids += ' '+id[0];
			if (id[1]) ids += ' '+id[1];
			if (id[2]) ids += ' '+id[2];
			if (id[3]) ids += ' '+id[3];
			ids += '</span>';
			let datetext;
			if (isSmartPhone() == true) datetext = '<div class="date" id="date-'+number+'">'+ids+date+'</div>';
			else datetext = '<div class="date" id="date-'+number+'">'+date+ids+'</div>';
			let mes = value.match(/<div class="message" id="msg-[0-9]+"> (.+) <\/div>/);
			let message;
			if (mes) message = mes[1];
			if (!message) return;
			let rnum = message.match(/&gt;&gt;([0-9]+)(?![-\d])/);
			if (rnum) rnum = rnum[1];
			if (document.getElementById('back-'+rnum)) {
			document.getElementById('back-'+rnum).innerHTML += '<a style="margin-left:5px;font-size:.7em;color:#34345c" href="javascript:void(0);">&gt;&gt;'+number+'</a>';
			let replycount = $('#back-'+rnum).children().length;
			if (replycount < 3) document.getElementById('number-'+rnum).style.color = '#518dc9';
			else if (replycount < 5) document.getElementById('number-'+rnum).style.color = '#a551c9';
			else if (replycount < 10) document.getElementById('number-'+rnum).style.color = 'darkred';
			else document.getElementById('number-'+rnum).style.color = 'darkgoldenrod';
			document.getElementById('rcount-'+rnum).innerHTML = replycount;
			document.getElementById('replys-'+rnum).style.display = "block";
			if (replycount == 3) plist.push(rnum);
			}
			let wiki = message.match(/.*(\[\[.+\]\]).*/);
			if (wiki) message = message.replace(wiki[1],          
                        function(){
			let a;
			   a = arguments[0].replace('[[','');
			   a = a.replace(']]','');
                            return '<a href="https://web.archive.org/web/20230323122143/https://ja.wikipedia.org/wiki/'+a+'" title="'+a+'" target="_blank">'+a+'</a>';
                        });
			let msgtext = '<div class="message" id="msg-'+number+'">'+message+'</div>';
			let newpost = document.createElement("div");
			newpost.className = 'post prev';
			newpost.id = number;
			newpost.dataset.date = 'NG';
			newpost.dataset.userid = dateids[2];
			newpost.dataset.id = number;
			if (isSmartPhone() == true) newpost.innerHTML = numtext+nametext+'<div class="menu" id="menu-'+number+'" style="display:none;"></div>'+msgtext+datetext+'<div id="replys-'+number+'" style="display:none;"><img class="aresicon" src="//web.archive.org/web/20230323122143/https://rentalbbs.net/static/ares.svg" width="12" height="12"><small id="rcount-'+number+'" style="margin-left:3px;color:#000;"></small> :<span id="back-'+number+'"></span></div>';
			else newpost.innerHTML = numtext+nametext+datetext+'<div class="menu" id="menu-'+number+'" style="display:none;"></div>'+msgtext+'<div id="replys-'+number+'" style="display:none;"><img class="aresicon" src="//web.archive.org/web/20230323122143/https://rentalbbs.net/static/ares.svg" width="12" height="12"><small id="rcount-'+number+'" style="margin-left:3px;color:#000;"></small> :<span id="back-'+number+'"></span></div>';
			let mae = number;
			mae--;
			if (document.getElementById(mae)) document.getElementById(mae).after(newpost);
			else document.getElementById('prevbutton').after(newpost);
			if (message.indexOf('<span class="AA">') != -1) {
			message = message.replace('<span class="AA">','');
			message = message.replace('</span>','');
			document.getElementById('msg-'+number).className += " AA";
			}
			if (message.indexOf('data-lightbox="image"') != -1) imglist.push(number);
			document.getElementById('msg-'+number).innerHTML = message;
			if (NG != 'NG') NG = WordCheck(name+mail+message);
			if (NG == 'NG') Muten(number);
			});
			getprev = false;
			if (!h) {
			 document.getElementById('ntxt').innerHTML = '前レスを取得しました';
			 notice();
			 document.getElementById('prevbutton').style.display = 'none';
			 document.getElementById('prev-hide').innerHTML = '';
			}else {
			 document.getElementById('ntxt').innerHTML = 'レス取得中 しばらくお待ちください';
			 notice();
			 document.getElementById('prev-hide').innerHTML = '.prev{display:none !important;}';
			}
		}
	};
}

function ID(did, n, num) {
			let slip = '';
			if (did.indexOf('ID:') != -1) {
			slip = did.substring(11);
			did = did.substring(0,11);
			}
			let idr = idlist[did];
			let idcount;
			if (idr) idcount = idr.length + 1;
			else {
			idcount = 1;
			idr = [];
			}
			if (idcount == 1) id = '<a class="id" href="javascript:void(0);" onclick="IdClick(\''+did+'\','+num+')">'+did+slip+'</a>';
			else if (idcount < 3) id = '<a class="id" href="javascript:void(0);" onclick="IdClick(\''+did+'\','+num+')" style="color: #518dc9;">'+did+slip+'('+idcount+')</a>';
			else if (idcount < 5) id = '<a class="id" href="javascript:void(0);" onclick="IdClick(\''+did+'\','+num+')" style="color: #a551c9;">'+did+slip+'('+idcount+')</a>';
			else if (idcount < 10) id = '<a class="id" href="javascript:void(0);" onclick="IdClick(\''+did+'\','+num+')" style="color: darkred;">'+did+slip+'('+idcount+')</a>';
			else id = '<a class="id" href="javascript:void(0);" onclick="IdClick(\''+did+'\','+num+')" style="color: darkgoldenrod;">'+did+slip+'('+idcount+')</a>';
			idr[idcount-1] = num;
			idlist[did] = idr;
			return id;
}

function nameid(nameid, a, num) {
			let slip, slip_name, slip_ip, slip_ua, ip, ncolor;
			if (isSmartPhone() == true) ncolor = 'color: #4d4d4d;';
			else ncolor = 'color: green;';
			nameid = nameid.replace('<b> ', '');
			nameid = nameid.replace('<b>', '');
			nameid = nameid.replace(')', '');
			nameid = nameid.replace('(', '');
			nameid = nameid.replace('[', '');
			nameid = nameid.replace(']', '');
			if (nameid.indexOf(' ') != -1) {
			let bbs_slip = nameid.split(' ');
			slip_name = bbs_slip[0];
			if (bbs_slip[1].indexOf('-') != -1) {
			slip = true;
			let slip_sub = bbs_slip[1].split('-');
			slip_ip = slip_sub[0];
			slip_ua = slip_sub[1];
			}
			else ip = bbs_slip[1];
			if (!ip) ip = bbs_slip[2];
			}
			if (!slip_name) {
			let idr = idlist[nameid];
			let idcount;
			if (idr) idcount = idr.length + 1;
			else {
			idcount = 1;
			idr = [];
			}
			idr[idcount-1] = num;
			idlist[nameid] = idr;
			if (idcount == 1) nameid = '(<a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+nameid+'\','+num+')" style="'+ncolor+'">'+nameid+'</a>)';
			else nameid = '(<a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+nameid+'\','+num+')" style="'+ncolor+'">'+nameid+'('+idcount+')</a>)';
			}
			else if (slip_name && ip && slip_ip) {
			let idr1 = idlist[ip];
			let idcount1, idcount2;
			if (idr1) idcount1 = idr1.length + 1;
			else {
			idcount1 = 1;
			idr1 = [];
			}
			idr1[idcount1-1] = num;
			idlist[ip] = idr1;
			let idr2 = idlist[slip_ip+'-'+slip_ua];
			if (idr2) idcount2 = idr2.length + 1;
			else {
			idcount2 = 1;
			idr2 = [];
			}
			idr2[idcount2-1] = num;
			idlist[slip_ip+'-'+slip_ua] = idr2;
			if (idcount1 == 1 && idcount2 == 1) nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_ip+'-'+slip_ua+'\','+num+')" style="'+ncolor+'">'+slip_ip+'-'+slip_ua+'</a> <a class="id" href="javascript:void(0);" onclick="IdClick(\''+ip+'\','+num+')" style="'+ncolor+'">'+ip+'</a>)';
			else if (idcount2 == 1) nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_ip+'-'+slip_ua+'\','+num+')" style="'+ncolor+'">'+slip_ip+'-'+slip_ua+'</a> <a class="id" href="javascript:void(0);" onclick="IdClick(\''+ip+'\','+num+')" style="'+ncolor+'">'+ip+'('+idcount1+')</a>)';
			else if (idcount1 == 1) nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_ip+'-'+slip_ua+'\','+num+')" style="'+ncolor+'">'+slip_ip+'-'+slip_ua+'('+idcount2+')</a> <a class="id" href="javascript:void(0);" onclick="IdClick(\''+ip+'\','+num+')" style="'+ncolor+'">'+ip+'</a>)';
			else nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_ip+'-'+slip_ua+'\','+num+')" style="'+ncolor+'">'+slip_ip+'-'+slip_ua+'('+idcount2+')</a> <a class="id" href="javascript:void(0);" onclick="IdClick(\''+ip+'\','+num+')" style="'+ncolor+'">'+ip+'('+idcount1+')</a>)';
			}
			else if (slip_name && ip) {
			let idr = idlist[ip];
			let idcount;
			if (idr) idcount = idr.length + 1;
			else {
			idcount = 1;
			idr = [];
			}
			if (idcount == 1) nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+ip+'\','+num+')" style="'+ncolor+'">'+ip+'</a>)';
			else nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+ip+'\','+num+')" style="'+ncolor+'">'+ip+'('+idcount+')</a>)';
			idr[idcount-1] = num;
			idlist[ip] = idr;
			}
			else if (slip_name && slip_ip) {
			let idr = idlist[slip_ip+'-'+slip_ua];
			let idcount;
			if (idr) idcount = idr.length + 1;
			else {
			idcount = 1;
			idr = [];
			}
			idr[idcount-1] = num;
			idlist[slip_ip+'-'+slip_ua] = idr;
			if (idcount == 1) nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_ip+'-'+slip_ua+'\','+num+')" style="'+ncolor+'">'+slip_ip+'-'+slip_ua+'</a>)';
			else nameid = '('+slip_name+' <a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_ip+'-'+slip_ua+'\','+num+')" style="'+ncolor+'">'+slip_ip+'-'+slip_ua+'('+idcount+')</a>)';
			}
			else {
			let idr = idlist[slip_name];
			let idcount;
			if (idr) idcount = idr.length + 1;
			else {
			idcount = 1;
			idr = [];
			}
			idr[idcount-1] = num;
			idlist[slip_name] = idr;
			if (idcount == 1) nameid = '(<a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_name+'\','+num+')" style="'+ncolor+'">'+slip_name+'</a>)';
			else nameid = '(<a class="id id2" href="javascript:void(0);" onclick="IdClick(\''+slip_name+'\','+num+')">'+slip_name+'('+idcount+')</a>)';
			}
			return nameid;
}

function mute(target) {
	if (target == 'list') {
	let mlisthtml = '<div style="font-weight:bold;">ミュート一覧</div>※クリックするとミュートが解除されます<br>';
			for (let i = 0; i < mutelist.length; i++) {
			mlisthtml += '<a class="menulink" href="javascript:void(0);" onclick="unmute(\''+mutelist[i]+'\')">'+mutelist[i]+'</a>&emsp;';
			}
	document.getElementById('modal_text').innerHTML = mlisthtml;
	document.getElementById('rModal').style.display = 'block';
	return;
	}
	if (target == 'reset') {
			mutelist = [];
			mutejson = JSON.stringify(mutelist, undefined, 1);
			localStorage.setItem('mutelist', mutejson);
			document.getElementById('ntxt').innerHTML = 'ミュートをリセットしました';
			notice();
	return;
	}
			let a;
			for (let i = 0; i < mutelist.length; i++) {
			if (target == mutelist[i]) {
			a = true;
			break;
			}
			}
			if (a == true) return;
			let mutecount = mutelist.length + 1;
			mutelist[mutecount-1] = target;
			mutejson = JSON.stringify(mutelist, undefined, 1);
			localStorage.setItem('mutelist', mutejson);
			document.getElementById('ntxt').innerHTML = 'ミュートしました';
			notice();
}

function unmute(target) {
			let a;
			for (let i = 0; i < mutelist.length; i++) {
			if (target == mutelist[i]) {
			mutelist[i] = '';
			break;
			}
			}
			mutejson = JSON.stringify(mutelist, undefined, 1);
			localStorage.setItem('mutelist', mutejson);
			document.getElementById('ntxt').innerHTML = 'ミュートを解除しました';
			notice();
}

function MuteCheck(target) {
			let NG;
			for (let i = 0; i < mutelist.length; i++) {
			if (!mutelist[i]) continue;
			if (target.indexOf(mutelist[i]) != -1) {
			NG = true;
			break ;
			}
			}
			if (NG == true) return 'NG';
}

function WordCheck(target) {
			let NG;
			for (let i = 0; i < nglist.length; i++) {
			if (!nglist[i]) continue;
			if (target.indexOf(nglist[i]) != -1) {
			NG = true;
			break;
			}
			}
			if (NG == true) return 'NG';
}

function rclose() {
	document.getElementById('rModal').style.display = 'none';
	document.getElementById('modal_text').innerHTML = '';
}

function MenuClick(val) {
if (val.indexOf('Copyr-') != -1) {
	let n = val.replace('Copyr-', '');
  if (navigator.clipboard) {
	let d = document.getElementById('date-'+n).innerText.replace(/\([0-9]+.*\)/, '');
	let text = document.getElementById('number-'+n).innerText+document.getElementById('name-'+n).innerText+'：'+d+'\n'+document.getElementById('msg-'+n).innerText;
   navigator.clipboard.writeText(text).then(function () {
  			document.getElementById('ntxt').innerHTML = 'コピーしました';
			notice();
   })
  }else {
			document.getElementById('ntxt').innerHTML = 'コピーできません';
			notice();
  }
return;
}

if (val.indexOf('Copyur-') != -1) {
	let n = val.replace('Copyur-', '');
  if (navigator.clipboard) {
	let d = document.getElementById('date-'+n).innerText.replace(/\([0-9]+.*\)/, '');
	let url = 'https://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/'+n;
	let text = url+'\n'+document.getElementById('number-'+n).innerText+document.getElementById('name-'+n).innerText+'：'+d+'\n'+document.getElementById('msg-'+n).innerText;
   navigator.clipboard.writeText(text).then(function () {
  			document.getElementById('ntxt').innerHTML = 'コピーしました';
			notice();
   })
  }else {
			document.getElementById('ntxt').innerHTML = 'コピーできません';
			notice();
  }
return;
}

if (val.indexOf('Copy4-') != -1) {
	let n = val.replace('Copy4-', '');
  if (navigator.clipboard) {
	let d = document.getElementById('date-'+n).innerText.replace(/\([0-9]+.*\)/, '');
	let url = 'https://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/'+n;
	let text = url+' '+d;
   navigator.clipboard.writeText(text).then(function () {
  			document.getElementById('ntxt').innerHTML = 'コピーしました';
			notice();
   })
  }else {
			document.getElementById('ntxt').innerHTML = 'コピーできません';
			notice();
  }
return;
}

if (val.indexOf('Copytur-') != -1) {
	let n = val.replace('Copytur-', '');
  if (navigator.clipboard) {
	let d = document.getElementById('date-'+n).innerText.replace(/\([0-9]+.*\)/, '');
	let url = 'https://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/'+n;
	let text = document.title+'\n'+url+'\n'+document.getElementById('number-'+n).innerText+document.getElementById('name-'+n).innerText+'：'+d+'\n'+document.getElementById('msg-'+n).innerText;
   navigator.clipboard.writeText(text).then(function () {
  			document.getElementById('ntxt').innerHTML = 'コピーしました';
			notice();
   })
  }else {
			document.getElementById('ntxt').innerHTML = 'コピーできません';
			notice();
  }
return;
}

if (val.indexOf('Copyu-') != -1) {
	let n = val.replace('Copyu-', '');
  if (navigator.clipboard) {
	let url = 'https://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/'+n;
   navigator.clipboard.writeText(url).then(function () {
  			document.getElementById('ntxt').innerHTML = 'コピーしました';
			notice();
   })
  }else {
			document.getElementById('ntxt').innerHTML = 'コピーできません';
			notice();
  }
return;
}

if (val == "CreateThread") {
if (!document.getElementById('msg-1')) {
			document.getElementById('ntxt').innerHTML = '次スレッド作成は>>1が表示されている場合のみ使用できます';
			notice();
}
let nextsubject = document.title;
if (nextsubject.match(/(\d+)/)) nextsubject = nextsubject.replace(/(\d+)/,           
                        function(){
                            return ++arguments[1];
                        });
else nextsubject += ' Part2';
document.getElementById('modal_text').innerHTML = '<div style="font-weight:bold;">次スレッド作成</div><form method="POST" id="create-post" action="/test/bbs.cgi?captcha=true"><input type="submit" value="新規スレッド作成" name="submit"><br>スレッドタイトル：<input type="text" name="subject" style="min-width: 35em;" value="'+nextsubject+'"><br>名前：<input type="text" name="FROM" style="width: 10em;" value="'+getCookie("NAME")+'"> E-mail：<input type="text" name="mail" style="width: 10em;" value="'+getCookie("MAIL")+'"> <label class="noselect" title="スレをsageで作成"><input value="sage" type="checkbox" name="mail">sage</label><br><textarea style="min-width: 30em; height: 10.0em; word-wrap: break-word;" rows="4" cols="12" name="MESSAGE">'+document.getElementById('msg-1').innerText+'\n\n■ 前スレ (立った日：'+document.getElementById('date-1').innerText+')\n'+document.title+'\nhttps://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/</textarea><input type="hidden" name="bbs" value="'+bbs+'"></form>';
document.getElementById('rModal').style.display = 'block';
return;
}
if (val == "CopyThreadLink") {
  if (navigator.clipboard) {
	let url = 'https://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/';
	let text = document.title+'\n'+url;
   navigator.clipboard.writeText(text).then(function () {
  			document.getElementById('ntxt').innerHTML = 'コピーしました';
			notice();
   })
  }else {
			document.getElementById('ntxt').innerHTML = 'コピーできません';
			notice();
  }
return;
}
if (val == "picture") {
			let imgcount = imglist.length;
			let html = '<dl style="background-color: lavender; border: 1px outset lavender;">';
			html += '<div><span style="font-weight:bold;">画像レス</span> '+imgcount+'件</div>'
			imglist.forEach(function(value) {
			html += document.getElementById(value).innerHTML;
			});
			html += '<br><br></dl>';
document.getElementById('modal_text').innerHTML = html;
document.getElementById('rModal').style.display = 'block';
return;
}
if (val == "popular") {
			let pcount = plist.length;
			let html = '<dl style="background-color: lavender; border: 1px outset lavender;">';
			html += '<div><span style="font-weight:bold;">人気レス</span> '+pcount+'件</div>'
			plist.forEach(function(value) {
			html += document.getElementById(value).innerHTML;
			});
			html += '<br><br></dl>';
document.getElementById('modal_text').innerHTML = html;
document.getElementById('rModal').style.display = 'block';
return;
}
if (val == "setting") {
document.getElementById('modal_text').innerHTML = '<div id="optionInsideView" class="option_container_view"><div class="option_style_1"><div class="option_style_2">閲覧設定</div><div class="option_style_3">&emsp;</div><div class="option_style_4"><div class="option_style_5"><input class="option_style_6" '+spcheck+' id="spmode" type="checkbox">スマホ版</div><div class="option_style_5"><input class="option_style_6" id="darkmode" type="checkbox">ダークモード</div><div class="option_style_5"><input class="option_style_6" checked="" id="tView" name="auto_post" type="checkbox">ツリー表示</div><div class="option_style_5"><input class="option_style_6" checked="" id="ts_hide" type="checkbox">ツリー表示で重複したレスを非表示</div><div class="option_style_5"><input class="option_style_6" checked="" id="arecheck" type="checkbox">5秒間隔で自動更新する</div><div class="option_style_5"><input class="option_style_6" checked="" id="ankfixed" type="checkbox">返信時の入力フォーム位置固定</div><div class="option_style_5"><input class="option_style_6" id="autoscroll" type="checkbox">新着投稿の位置まで自動スクロール</div><div class="option_style_5"><input class="option_style_6" id="a_hide" type="checkbox">画像のサムネイル表示をオフにする</div><div class="option_style_5"><input class="option_style_6" id="rcaptcha" type="checkbox">reCAPTCHAを無効にする</div></div><div class="option_style_11"><button id="saveOptions" class="option_style_12" onclick="setoption()">変更を保存</button><button id="cancelOptions" class="option_style_13" onclick="rclose()">キャンセル</button></div></div></div>';
document.getElementById('rModal').style.display = 'block';
return;
}
if (val == "ngword") {
	let nlisthtml = '<div style="font-weight:bold;">NGワード一覧</div>※クリックすると解除されます<br>';
	nlisthtml += '<input type="text" id="addngword"><button onclick="NGWORD()">追加</button>&emsp;<button onclick="unngword(\'reset\')">リセット</button><br>'
			for (let i = 0; i < nglist.length; i++) {
			nlisthtml += '<a class="menulink" href="javascript:void(0);" onclick="unngword(\''+nglist[i]+'\')">'+nglist[i]+'</a>&emsp;';
			}
	document.getElementById('modal_text').innerHTML = nlisthtml;
	document.getElementById('rModal').style.display = 'block';
return;
}
if (val == "ngtitle") {
	let nlisthtml = '<div style="font-weight:bold;">NGタイトル一覧</div>※クリックすると解除されます<br>';
	nlisthtml += '<input type="text" id="addngtitle"><button onclick="NGTITLE()">追加</button>&emsp;<button onclick="unngtitle(\'reset\')">リセット</button><br>'
			for (let i = 0; i < ntlist.length; i++) {
			nlisthtml += '<a class="menulink" href="javascript:void(0);" onclick="unngtitle(\''+ntlist[i]+'\')">'+ntlist[i]+'</a>&emsp;';
			}
	document.getElementById('modal_text').innerHTML = nlisthtml;
	document.getElementById('rModal').style.display = 'block';
return;
}
}

function setoption() {
	let tView,tshide,ghide,reCAPTCHA,ngword;
	if (document.getElementById('tView').checked == true) tView = true;
	else tView = false;
	localStorage.setItem('treeView', tView);
	if (document.getElementById('ts_hide').checked == true) tshide = true;
	else tshide = false;
	localStorage.setItem('tshide', tshide);
	if (document.getElementById('a_hide').checked == true) ghide = 'all';
	localStorage.setItem('ghide', ghide);
	if (document.getElementById('rcaptcha').checked == true) reCAPTCHA = false;
	else reCAPTCHA = true;
	localStorage.setItem('reCAPTCHA', reCAPTCHA);
	if (document.getElementById('arecheck').checked == true) areload = true;
	else areload = false;
	localStorage.setItem('areload', areload);
	if (document.getElementById('ankfixed').checked == true) ankfixed = true;
	else ankfixed = false;
	localStorage.setItem('ankfixed', ankfixed);
	if (document.getElementById('darkmode').checked == true) darkmode = true;
	else darkmode = false;
	localStorage.setItem('darkmode', darkmode);
	if (document.getElementById('spmode').checked == true) viewer = 'sp';
	else viewer = 'pc';
	localStorage.setItem('viewer', viewer);
	if (document.getElementById('autoscroll').checked == true) autoscroll = true;
	else autoscroll = false;
	localStorage.setItem('autoscroll', autoscroll);
	rclose();
}

function NGWORD() {
			let target = document.getElementById('addngword').value;
			let a;
			for (let i = 0; i < nglist.length; i++) {
			if (target == nglist[i]) {
			a = true;
			break;
			}
			}
			if (a == true) return;
			let ngcount = nglist.length + 1;
			nglist[ngcount-1] = target;
			ngjson = JSON.stringify(nglist, undefined, 1);
			localStorage.setItem('nglist', ngjson);
			document.getElementById('ntxt').innerHTML = '追加しました';
			notice();
}

function NGTITLE() {
			let target = document.getElementById('addngtitle').value;
			let a;
			for (let i = 0; i < ntlist.length; i++) {
			if (target == ntlist[i]) {
			a = true;
			break;
			}
			}
			if (a == true) return;
			let ntcount = ntlist.length + 1;
			ntlist[ntcount-1] = target;
			ntjson = JSON.stringify(ntlist, undefined, 1);
			localStorage.setItem('ngtitle', ntjson);
			document.getElementById('ntxt').innerHTML = '追加しました';
			notice();
}

function unngword(target) {
	if (target == 'reset') {
			nglist = [];
			ngjson = JSON.stringify(nglist, undefined, 1);
			localStorage.setItem('nglist', ngjson);
			document.getElementById('ntxt').innerHTML = 'リセットしました';
			notice();
	return;
	}
			let a;
			for (let i = 0; i < nglist.length; i++) {
			if (target == nglist[i]) {
			nglist[i] = '';
			break;
			}
			}
			ngjson = JSON.stringify(nglist, undefined, 1);
			localStorage.setItem('nglist', ngjson);
			document.getElementById('ntxt').innerHTML = '解除しました';
			notice();
}

function unngtitle(target) {
	if (target == 'reset') {
			ntlist = [];
			ntjson = JSON.stringify(ntlist, undefined, 1);
			localStorage.setItem('ngtitle', ntjson);
			document.getElementById('ntxt').innerHTML = 'リセットしました';
			notice();
	return;
	}
			let a;
			for (let i = 0; i < ntlist.length; i++) {
			if (target == ntlist[i]) {
			ntlist[i] = '';
			break;
			}
			}
			ntjson = JSON.stringify(ntlist, undefined, 1);
			localStorage.setItem('ntlist', ngjson);
			document.getElementById('ntxt').innerHTML = '解除しました';
			notice();
}


function Muten(number) {
document.getElementById(number).style.display = 'none';
document.body.innerHTML += '<style>.tv-'+number+'{display:none !important;}#reply-'+number+'{display:none !important;}</style>';
}

function Report(val) {
let url = 'https://'+location.host+'/test/read.cgi/'+bbs+'/'+key+'/';
if (val != "thread") {
url += val;
val = '&gt;&gt;'+val;
}
else val = 'スレッド';
document.getElementById('modal_text').innerHTML = '<div style="font-weight:bold;">通報('+val+')</div><form method="POST" id="report-post" action="/test/bbs.cgi?captcha=true"><div style="display:table-cell;padding:5px;margin:5px;">理由：<select name="FROM" style="width: 100%;padding:10px;border-radius:5px;border: 1px solid #888888;"><option>荒らし・スパム</option><option>誹謗中傷</option><option>個人情報</option><option>宣伝・業者</option><option>掲示板・スレッドの趣旨とは違う投稿</option><option>連続投稿・重複</option><option>エログロ不快な画像</option><option>荒らし依頼</option><option>差別・蔑視</option><option>違法な情報</option><option>児童ポルノ</option><option>その他</option></select></div> E-mail：<input type="text" name="mail" style="min-width: 25em"> <br>タイトル・URL・備考：<textarea style="min-width: 30em; height: 10.0em; word-wrap: break-word;" rows="4" cols="12" name="MESSAGE">'+document.title+'\n'+url+'\n</textarea><input type="hidden" name="bbs" value="saku"><input type="hidden" name="key" value="9000000001"><br><input type="submit" value="書き込む" name="submit"></form>';
document.getElementById('rModal').style.display = 'block';
}

function notice() {
	if (document.getElementById('notific').style.display != "none") return;
			document.getElementById('notific').style.display = "block";
			document.getElementById('notific').style.opacity = 1;
			$("#notific").fadeTo(3000, 0, closenotice);
}
function closenotice() {
	document.getElementById('notific').style.display = "none";
}

function upload() {
  const preview = document.querySelector('img');
  const file = document.querySelector('input[type=file]').files[0];
  const reader = new FileReader();

  reader.addEventListener("load", () => {
    base64Url = reader.result;
    base64 = base64Url.replace(new RegExp('data.*base64,'), '');
	imgur();
  }, false);

  if (file) {
    reader.readAsDataURL(file);
  }
	/// APIに渡すときは先頭の data:~~~base64 を除外

function imgur() {
$.ajax({
  url: 'https://web.archive.org/web/20230323122143/https://api.imgur.com/3/image',
  method: 'POST',
  headers: {
	"Authorization": 'Client-ID 34ee59e33373302'
  },
  data: {
    image: base64,
    type: 'base64'
  },
  success: function(r){
	imgurlink = r.data.link
	document.getElementById('bbs-textarea').value += '\n'+imgurlink; 
	document.getElementById('ntxt').innerHTML = '画像をアップロードしました';
	notice();
  },

  error: function () {
	document.getElementById('ntxt').innerHTML = 'アップロードできません';
	notice();
  }
});

}

}

function time() {
var date = new Date();
var a = date.getTime();
return Math.floor(a / 1000);
}

function FixedForm() {
    if (document.getElementById("isFixedForm").checked) {
     localStorage.setItem('formfixed', true);
     document.getElementById('postForm').style.backgroundColor = 'honeydew';
     document.getElementById('postForm').style.border = '1px outset honeydew';
     document.getElementById('postForm').style.position = 'fixed';
     document.getElementById('postForm').style.zIndex = '1';
	if (isSmartPhone() == true) {
     document.getElementById('postForm').style.bottom = '0';
     document.getElementById('postForm').style.left = '0';
	}else {
     document.getElementById('postForm').style.bottom = '5px';
     document.getElementById('postForm').style.left = '10px';
	}
    } else {
     localStorage.setItem('formfixed', false);
     document.getElementById('postForm').style.backgroundColor = '';
     document.getElementById('postForm').style.border = '';
     document.getElementById('postForm').style.bottom = '';
     document.getElementById('postForm').style.position = '';
     document.getElementById('postForm').style.zIndex = '';
     document.getElementById('postForm').style.right = '';
     document.getElementById('bbs-textarea').style.height = '';
  }
}

function MSG() {
 if (document.getElementById('bbs-textarea').value) {
  sessionStorage.setItem('text', document.getElementById('bbs-textarea').value);
  localStorage.setItem('text2', document.getElementById('bbs-textarea').value);
 }
}
function BackMSG() {
 document.getElementById('bbs-textarea').value = localStorage.getItem('text2');
}
}

