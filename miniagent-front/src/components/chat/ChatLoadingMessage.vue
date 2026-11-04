<template>
  <article class="message-row assistant">
    <div class="message-side">
      <div class="message-avatar assistant-avatar">
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" xmlns="http://www.w3.org/2000/svg">
          <path d="M12 2L2 7L12 12L22 7L12 2Z" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
          <path d="M2 17L12 22L22 17" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
          <path d="M2 12L12 17L22 12" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
        </svg>
      </div>
    </div>

    <div class="message-stack assistant">
      <div class="message-meta">
        <span>Ragent</span>
        <span class="thinking-label">思考中</span>
      </div>
      <div class="message-bubble loading-bubble">
        <span></span>
        <span></span>
        <span></span>
      </div>
    </div>
  </article>
</template>