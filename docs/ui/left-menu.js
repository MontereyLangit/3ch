// 左サイドバーの開閉（モック用）
(function () {
  var root = document.documentElement;
  var menu = document.querySelector('.left-menu');
  var wide = matchMedia('(min-width:1280px)');
  function isOpen() {
    var s = root.dataset.leftMenu;
    return s ? s === 'open' : wide.matches;
  }
  function set(open) {
    root.dataset.leftMenu = open ? 'open' : 'closed';
  }
  document.querySelector('.left-menu-tab').addEventListener('click', function () { set(true); });
  document.querySelector('.left-menu-close').addEventListener('click', function () { set(false); });
  // 狭い画面で重ねて開いているときは、外側のクリックと Esc で閉じる
  document.addEventListener('click', function (e) {
    if (!wide.matches && isOpen() && !menu.contains(e.target) && !e.target.closest('.left-menu-tab')) set(false);
  });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape' && !wide.matches && isOpen()) set(false);
  });
  // 画面幅が境目をまたいだら既定の状態に戻す
  wide.addEventListener('change', function () { delete root.dataset.leftMenu; });
})();
