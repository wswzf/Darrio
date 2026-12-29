using System;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;
using System.Diagnostics;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

// 仅在已授权的 Android 设备上添加同机已安装的客户端。没有导出或安装 APK 的逻辑。
internal static class DarrioWork {
    private const string Target = "com.anthropic.claude";
    private const string Guard = "app.darrio.guard";
    private const string Version = "@@VERSION@@";
    private static readonly string[] Trusted = { /*@@HASHES@@*/ };
    private static readonly Regex SerialOk = new Regex(@"^[A-Za-z0-9][A-Za-z0-9_.:\-]{0,126}$");
    private static string tool, serial;

    private static void Require(bool condition, string error) {
        if (!condition) throw new InvalidOperationException(error);
    }
    private static string FindTool() {
        string folder = AppDomain.CurrentDomain.BaseDirectory;
        var paths = new List<string> {
            Path.Combine(folder,"platform-tools","adb.exe"),
            Path.Combine(folder,"adb.exe")
        };
        string sdk = Environment.GetEnvironmentVariable("ANDROID_HOME");
        if (!String.IsNullOrWhiteSpace(sdk) && Path.IsPathRooted(sdk)) paths.Add(Path.Combine(sdk,"platform-tools","adb.exe"));
        foreach (var item in (Environment.GetEnvironmentVariable("PATH") ?? "").Split(';')) {
            var p = item.Trim().Trim('"');
            if (p.Length>2 && Path.IsPathRooted(p) && !p.StartsWith(@"\\") && !p.Contains("%"))
                paths.Add(Path.Combine(p, "adb.exe"));
        }
        return paths.FirstOrDefault(File.Exists);
    }
    private static string Invoke(string args) {
        var start = new ProcessStartInfo(tool,args) {
            UseShellExecute=false, CreateNoWindow=true, RedirectStandardInput=true, RedirectStandardOutput=true, RedirectStandardError=true,
            StandardOutputEncoding=Encoding.UTF8, StandardErrorEncoding=Encoding.UTF8
        };
        using (var p = Process.Start(start)) {
            p.StandardInput.Close();
            Task<string> data=p.StandardOutput.ReadToEndAsync();
            Task<string> err=p.StandardError.ReadToEndAsync();
            if (!p.WaitForExit(35000)) {
                try { p.Kill(); } catch {}
                throw new InvalidOperationException("设备响应超时。请在手机上核对连接、授权和工作资料状态。");
            }
            string result=data.Result.Trim(), error=err.Result.Trim();
            Require(p.ExitCode==0 && !Regex.IsMatch(result+"\n"+error,@"(?im)^(?:error:|adb:|SecurityException|java\.lang\.|Failure \[|Exception occurred)"),
                "设备未执行这项请求。请检查手机授权、工作资料和厂商的设备管理限制。");
            return result;
        }
    }
    private static void SelectDevice(string selection) {
        string devices=Invoke("devices -l");
        var ids=new List<string>();
        foreach (string line in devices.Split('\n')) {
            Match item=Regex.Match(line,@"^(\S+)\s+(device|unauthorized|offline|recovery|bootloader|sideload|no permissions)\b");
            if(!item.Success)continue;
            string name=item.Groups[1].Value;
            if(!SerialOk.IsMatch(name)) continue;
            if(item.Groups[2].Value=="device") ids.Add(name);
            else Console.WriteLine("  设备 {0} 暂不可用，请查看手机的调试授权。",name);
        }
        Require(ids.Count>0,"没有找到已授权的设备。请连接数据线，在本人的手机上确认这台可信电脑。");
        if (selection!=null) {
            Require(ids.Contains(selection),"所选设备不在线或尚未授权。");
            serial=selection;
        } else if (ids.Count==1) serial=ids[0];
        else {
            Console.WriteLine("检测到多台设备，请核对序列号。");
            for(int i=0;i<ids.Count;i++)Console.WriteLine("  {0}.  {1}",i+1,ids[i]);
            Console.Write("输入目标设备的编号，直接回车可退出  ");
            int n;
            Require(Int32.TryParse(Console.ReadLine(),out n) && n>0 && n<=ids.Count,"未选择有效的目标设备。");
            serial=ids[n-1];
        }
    }
    private static string Shell(string command) {
        Require(serial!=null && SerialOk.IsMatch(serial),"需要先指定设备。");
        return Invoke("-s "+serial+" shell "+command);
    }
    private static bool Has(int user,string packageName,bool enabled) {
        string text=Shell("pm list packages "+(enabled?"-e ":"")+"--user "+user+" "+packageName);
        return text.Split('\n').Any(s=>s.Trim()=="package:"+packageName);
    }
    private static int Inspect() {
        Require(Shell("am get-current-user")=="0","请先回到手机的主用户空间。本工具不会切换系统用户。");
        var users=Shell("pm list users");
        var policy=Shell("dumpsys device_policy");
        var candidates=new List<int>();
        foreach(Match m in Regex.Matches(policy,@"(?im)^\s*Profile Owner \(User ([0-9]+)\):[ \t]*\r?\n\s*admin=ComponentInfo\{app\.darrio\.guard/(?:app\.darrio\.guard)?\.WorkAdmin\}")) {
            int id;
            if(!Int32.TryParse(m.Groups[1].Value,out id) || id<=0)continue;
            Match u=Regex.Match(users,@"(?im)UserInfo\{"+id+@":[^\r\n{}]+:([A-Fa-f0-9]+)\}[ \t]+running\b");
            if(!u.Success)continue;
            uint flags=Convert.ToUInt32(u.Groups[1].Value,16);
            // FLAG_MANAGED_PROFILE, not FLAG_DISABLED or FLAG_QUIET_MODE
            if((flags & 0x20u)!=0 && (flags & 0xc0u)==0) candidates.Add(id);
        }
        Require(candidates.Count==1,"没有唯一、已启用且归 Darrio 管理的工作资料。请在手机创建或恢复工作资料，解锁后再试。");
        int work=candidates[0];
        Require(Has(work,Guard,true) && Has(0,Guard,true),"请确认两个空间都装有正式版 Darrio，且均已启用。");
        string path=Shell("pm path --user "+work+" "+Guard);
        Require(Regex.IsMatch(path,@"^package:/data/app/[A-Za-z0-9_.=~+/\-]+/base\.apk$") && !path.Contains(".."),"无法核对 Darrio 的标准安装路径。");
        string hash=Shell("sha256sum "+path.Substring(8)).Split(' ')[0].ToLowerInvariant();
        Require(Trusted.Contains(hash),"Darrio 版本或摘要不匹配。请从同一发布件取得工作资料助手与安装包。");
        Require(Has(0,Target,true),"请先从可信来源在个人空间安装并启用官方 Claude。");
        return work;
    }
    private static int Run(string[] args) {
        bool check=false;
        string choice=null;
        foreach(string a in args) {
            if(a=="--check") check=true;
            else if(a.StartsWith("--serial=") && choice==null && SerialOk.IsMatch(a.Substring(9))) choice=a.Substring(9);
            else throw new InvalidOperationException("参数无效。支持 --check 只检查和 --serial=设备序列号 选择设备。");
        }
        tool=FindTool();
        Require(!String.IsNullOrEmpty(tool),"没有找到安卓平台工具。请从官方页面下载并解压到本助手旁边的 platform-tools 文件夹。\nhttps://developer.android.com/tools/releases/platform-tools");
        SelectDevice(choice);
        Console.WriteLine("  设备    {0}",serial);
        int work=Inspect();
        Console.WriteLine("  工作资料编号    {0}    Darrio 安装包已核对",work);
        if(Has(work,Target,false)){
            Require(Has(work,Target,true),"工作资料已有应用但未启用。请在该资料的系统应用设置中检查。");
            Console.WriteLine("工作资料已安装并启用 Claude，无需再次添加。");
            return 0;
        }
        if(check) {
            Console.WriteLine("检查通过。未更改手机。");
            return 0;
        }
        Console.WriteLine("\n仅为上述工作资料添加个人空间已经安装的同一应用。");
        Console.WriteLine("不下载客户端，不启动应用，不读取或迁移登录信息。请先确认个人空间安装来源可信。");
        Console.Write("同意添加请键入 {0} 并回车，其他输入取消  ",work);
        if(Console.ReadLine()!=work.ToString()){Console.WriteLine("已取消。");return 2;}
        SelectDevice(serial);
        Require(Inspect()==work && !Has(work,Target,false),"设备或安装状态已变化，请重新检查。");
        Shell("cmd package install-existing --user "+work+" "+Target);
        Require(Has(work,Target,true) && Has(0,Target,true),"未能确认添加成功，请到手机核对工作资料。");
        Console.WriteLine("已添加。请回到带公文包标记的 Darrio，重新检查安装状态。");
        return 0;
    }
    public static int Main(string[] args) {
        Console.OutputEncoding=new UTF8Encoding(false);
        Console.WriteLine("\n  Darrio  "+Version+"    工作资料助手\n");
        int code;
        try { code=Run(args); }
        catch(Exception error) {
            Console.WriteLine("未完成。"+(error is InvalidOperationException?error.Message:"无法读取设备或本地工具，请查看随附说明。"));
            code=1;
        }
        Console.WriteLine("\n完成后请关闭本次开启的 USB 调试，按需撤销电脑授权。");
        if(args.Length==0 && !Console.IsInputRedirected){Console.Write("按回车退出。");Console.ReadLine();}
        return code;
    }
}
