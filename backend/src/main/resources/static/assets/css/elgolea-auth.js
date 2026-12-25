/* EL GOLEA DEV — shared login behavior; no API assumptions are imposed. */
(function(){
  function setupPassword(input){
    if(!input || input.dataset.elgoleaAuthReady) return;
    input.dataset.elgoleaAuthReady='1'; const field=input.closest('.elgolea-auth-field') || input.parentElement; field.classList.add('has-toggle');
    const toggle=document.createElement('button'); toggle.type='button'; toggle.className='elgolea-auth-password-toggle'; toggle.setAttribute('aria-label','إظهار كلمة المرور'); toggle.textContent='◉';
    toggle.addEventListener('click',()=>{const shown=input.type==='text'; input.type=shown?'password':'text'; toggle.textContent=shown?'◉':'○'; toggle.setAttribute('aria-label',shown?'إظهار كلمة المرور':'إخفاء كلمة المرور');}); field.appendChild(toggle);
    const caps=document.createElement('small'); caps.className='elgolea-auth-caps'; caps.textContent='تنبيه: زر CapsLock مفعّل'; field.appendChild(caps); input.addEventListener('keyup',e=>caps.classList.toggle('is-visible',!!e.getModifierState && e.getModifierState('CapsLock')));
  }
  function init(){document.querySelectorAll('input[type=password]').forEach(setupPassword); document.querySelectorAll('form').forEach(form=>form.addEventListener('submit',()=>{const btn=form.querySelector('button[type=submit]'); if(btn){btn.disabled=true; btn.dataset.originalText=btn.textContent; btn.textContent='جارٍ التحقق...';}}));}
  if(document.readyState==='loading') document.addEventListener('DOMContentLoaded',init); else init(); window.ElGoleaAuthUI={init,setupPassword};
})();
