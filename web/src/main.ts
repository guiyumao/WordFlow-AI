import {createApp} from 'vue';
import App from './App.vue';
import './theme.css';
// Phase-1 learner design system. Scoped to .wf-* classes, the login .entrance block and tokens,
// so the admin (theme.css only) stays untouched.
import './design.css';
// Phase-3 motion & surface polish: state feedback, stagger entrances, glass chrome and elevation.
import './motion.css';
// Phase-2 legacy tools skin: every selector is scoped to .wf-legacy-skin descendants so the
// login page, admin console, assistant and phase-1 views stay exactly as designed.
import './legacy-skin.css';
import {ripple} from './ui/ripple';

const app = createApp(App);
// Global registration so every `v-ripple` usages in views resolves (previously silently no-op).
app.directive('ripple', ripple);
app.mount('#app');
