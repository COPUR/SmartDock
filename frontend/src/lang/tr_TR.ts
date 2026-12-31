import workspace from './modules/workspace.tr_TR';
import wallet from './modules/wallet.tr_TR';
import sandbox from './modules/sandbox.tr_TR';
import market from './modules/market.tr_TR';
import monitor from './modules/monitor.tr_TR';
import profile from './modules/profile.tr_TR';

export default {
  route: {
    dashboard: 'Ana Sayfa',
    document: 'Belgeler'
  },
  login: {
    welcome: 'Hoş geldiniz',
    tenant: 'Kiracı',
    tenantPlaceholder: 'Kiracı seçin',
    account: 'Hesap',
    phoneOrAccount: 'Telefon / Hesap',
    phoneOrAccountPlaceholder: 'Telefon numarası veya hesap',
    accountNotFound:
      'Bu hesap için erişilebilir bir kiracı bulunamadı (hesap mevcut değil veya kiracısı devre dışı/süresi dolmuş). Yöneticinizle iletişime geçin',
    specifyTenant: 'Belirli kiracıya giriş yap',
    specifyTenantPlaceholder: 'Giriş yapılacak kiracıyı seçin',
    pickTenantTitle: 'Kiracınızı seçin',
    pickTenantHint: 'Bu telefon/hesap birden fazla kiracıya bağlı. Devam etmek için birini seçin',
    otherWays: 'Diğer giriş yöntemleri',
    refreshCode: 'Doğrulama kodunu yenile',
    showPassword: 'Şifreyi göster',
    hidePassword: 'Şifreyi gizle',
    selectPlaceholder: 'Şirket adı seçin veya girin',
    username: 'Kullanıcı Adı',
    password: 'Şifre',
    login: 'Giriş Yap',
    logging: 'Giriş yapılıyor...',
    code: 'Doğrulama Kodu',
    rememberPassword: 'Beni hatırla',
    switchRegisterPage: 'Şimdi kayıt ol',
    forgotPassword: 'Şifremi unuttum?',
    forgotTitle: 'Şifre Sıfırla',
    forgotStep1:
      'Telefon numaranızı veya hesabınızı girin; hesaba bağlı e-posta adresine doğrulama kodu gönderilir (önce profilinizde e-posta bağlayın)',
    forgotLoginId: 'Telefon / Hesap',
    forgotSendCode: 'Kod Gönder',
    forgotPickTenant: 'Bu hesap birden fazla kuruma bağlı. Sıfırlamak istediğiniz kurumu seçin',
    forgotCodeSent: 'Kod {email} adresine gönderildi',
    forgotEmailCode: 'E-posta Kodu',
    forgotNewPassword: 'Yeni Şifre',
    forgotConfirmPassword: 'Yeni Şifreyi Onayla',
    forgotSubmit: 'Şifreyi Sıfırla',
    forgotSuccess: 'Şifre başarıyla sıfırlandı, lütfen yeni şifrenizle giriş yapın',
    agreementPrefix: 'Okudum ve kabul ediyorum: ',
    userAgreement: 'Kullanıcı Sözleşmesi',
    agreementConj: ' ve ',
    privacyPolicy: 'Gizlilik Politikası',
    agreementUncheckTip: 'Lütfen önce Kullanıcı Sözleşmesi ve Gizlilik Politikasını okuyup onaylayın',
    legalLinks: 'Yasal',
    rule: {
      tenantId: {
        required: 'Lütfen kiracı kimliğinizi girin'
      },
      username: {
        required: 'Lütfen telefon numaranızı veya hesabınızı girin'
      },
      password: {
        required: 'Lütfen şifrenizi girin',
        length: 'Şifre uzunluğu {min} ile {max} karakter arasında olmalıdır',
        pattern: 'Geçersiz karakterler içeremez: {strings}'
      },
      confirmPassword: {
        required: 'Lütfen şifrenizi tekrar girin',
        equalToPassword: 'Girilen iki şifre eşleşmiyor'
      },
      code: {
        required: 'Lütfen doğrulama kodunu girin'
      }
    },
    social: {
      wechat: 'WeChat ile Giriş',
      maxkey: 'MaxKey ile Giriş',
      topiam: 'TopIam ile Giriş',
      gitee: 'Gitee ile Giriş',
      github: 'GitHub ile Giriş'
    }
  },
  register: {
    selectPlaceholder: 'Şirket adı seçin veya girin',
    username: 'Kullanıcı Adı',
    password: 'Şifre',
    confirmPassword: 'Şifreyi Onayla',
    register: 'Kayıt Ol',
    registering: 'Kayıt olunuyor...',
    registerSuccess: 'Tebrikler, {username} hesabınız başarıyla oluşturuldu!',
    code: 'Doğrulama Kodu',
    switchLoginPage: 'Mevcut hesapla giriş yap',
    inviteOnly: 'Kayıt yalnızca davetiye ile açıktır',
    inviteOnlyTip: 'Kurum yöneticinizden davet bağlantısı isteyip tarayıcıda açarak kayıt olabilirsiniz.',
    inviteInvalidTip: 'Davet bağlantısı geçersiz veya süresi dolmuş. Yöneticinizden yeni bir davet isteyin.',
    joining: 'Katılmaya davet edildiniz',
    inviteRole: 'Kayıt sonrası rol',
    inviteExpire: 'Davet geçerlilik tarihi',
    phonenumber: 'Telefon Numarası (Giriş Hesabı)',
    nickName: 'Ad Soyad',
    email: 'E-posta (İsteğe bağlı)',
    rule: {
      tenantId: {
        required: 'Lütfen kiracı kimliğinizi girin'
      },
      username: {
        required: 'Lütfen hesabınızı girin',
        length: 'Kullanıcı hesabı uzunluğu {min} ile {max} karakter arasında olmalıdır'
      },
      phonenumber: {
        required: 'Lütfen telefon numaranızı girin',
        pattern: 'Geçerli bir 11 haneli telefon numarası girin'
      },
      nickName: {
        required: 'Lütfen adınızı ve soyadınızı girin',
        length: 'Ad soyad en fazla 30 karakter olabilir'
      },
      email: {
        pattern: 'Geçerli bir e-posta adresi girin'
      },
      password: {
        required: 'Lütfen şifrenizi girin',
        length: 'Şifre uzunluğu {min} ile {max} karakter arasında olmalıdır',
        pattern: 'Geçersiz karakterler içeremez: {strings}'
      },
      code: {
        required: 'Lütfen doğrulama kodunu girin'
      },
      confirmPassword: {
        required: 'Lütfen şifrenizi tekrar girin',
        equalToPassword: 'Girilen iki şifre eşleşmiyor'
      }
    }
  },
  navbar: {
    full: 'Tam Ekran',
    language: 'Dil',
    switchLanguageSuccess: 'Dil başarıyla değiştirildi!',
    dashboard: 'Ana Sayfa',
    document: 'Belgeler',
    message: 'Mesajlar',
    layoutSize: 'Yerleşim Boyutu',
    selectTenant: 'Kiracı Seç',
    layoutSetting: 'Yerleşim Ayarları',
    personalCenter: 'Kişisel Merkez',
    logout: 'Çıkış Yap'
  },
  workspace,
  wallet,
  sandbox,
  market,
  monitor,
  profile
};
