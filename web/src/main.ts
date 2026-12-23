import {createApp} from 'vue';
import App from './App.vue';
import './theme.css';
// Phase-1 learner design system. Scoped to .wf-* classes, the login .entrance block and tokens,
// so the admin (theme.css only) stays untouched.
import './design.css';
// Phase-2 legacy tools skin: every selector is scoped to .wf-legacy-skin descendants so the
// login page, admin console, assistant and phase-1 views stay exactly as designed.
import './legacy-skin.css';
createApp(App).mount('#app');
