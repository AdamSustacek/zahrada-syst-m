// Service worker – přijímá push oznámení ze serveru (i když je stránka zavřená
// nebo je uživatel odhlášený) a zobrazuje je. Musí ležet vedle index.html.
self.addEventListener("install",function(){self.skipWaiting();});
self.addEventListener("activate",function(e){e.waitUntil(self.clients.claim());});

// Příchozí push (datová zpráva z GitHub Actions skriptu scripts/notify.mjs)
self.addEventListener("push",function(e){
  var j={};
  try{j=e.data?e.data.json():{};}catch(err){}
  var d=j.data||j;
  var title=d.title||"🌿 Zahradní systém";
  e.waitUntil(self.clients.matchAll({type:"window",includeUncontrolled:true}).then(function(list){
    // Když uživatel právě má aplikaci otevřenou a viditelnou, ukáže se bublina přímo v aplikaci
    var visible=list.some(function(c){return c.visibilityState==="visible"&&c.focused;});
    if(visible)return;
    return self.registration.showNotification(title,{
      body:d.body||"",
      tag:d.tag||undefined,
      vibrate:[200,100,200]
    });
  }));
});

// Klik na oznámení otevře / zaostří okno aplikace
self.addEventListener("notificationclick",function(e){
  e.notification.close();
  e.waitUntil(self.clients.matchAll({type:"window",includeUncontrolled:true}).then(function(list){
    for(var i=0;i<list.length;i++){if("focus" in list[i])return list[i].focus();}
    if(self.clients.openWindow)return self.clients.openWindow("./");
  }));
});
